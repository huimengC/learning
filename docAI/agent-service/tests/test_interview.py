"""Dify official AI Front-end interviewer template + owned conversation/persistent turns."""
import json
from types import SimpleNamespace
import fakeredis
import pytest
from learning_agent.schemas import Principal
from learning_agent.store import RunStore
from app.interview import InterviewService,StartInterview,InterviewAnswer


@pytest.fixture
def setup():
    store=RunStore(fakeredis.FakeRedis(decode_responses=True),'interview-test')
    document={'id':'resume-7','version':2,'status':'active','content':'Resume fixture: implemented Java cache and document indexing.'}
    allowed={'7'}
    def read(p,doc):
        if p.user_id not in allowed:raise PermissionError('Document access denied')
        assert doc=='resume-7'
        return document
    class Model:
        def __init__(self):self.calls=[];self.error=False
        def chat(self,messages):
            self.calls.append(messages)
            if self.error:raise RuntimeError('offline model unavailable')
            return ['Describe your cache project.','Feedback: explain failure recovery. Next: how did you validate indexing?','Interview report: concrete project evidence and suggested practice.'][min(len(self.calls)-1,2)]
    model=Model();service=InterviewService(store,read,model)
    principal=Principal(user_id='7',scopes={'agent:run','document:read','text:use'},bearer='never-send-this-token-to-model')
    return service,store,principal,model,document,allowed


def start(service,principal,max_questions=2):
    return service.start(principal,StartInterview(resumeDocumentId='resume-7',targetRole='Java backend engineer',maxQuestions=max_questions))


def test_resume_interview_has_persistent_turns_and_finishes_after_the_selected_question_count(setup):
    service,store,p,model,document,_=setup
    first=start(service,p);identity=first['interviewId']
    assert first['asked']==1 and first['status']=='in_progress'
    assert first['message']=='Describe your cache project.'
    second=service.answer(p,identity,InterviewAnswer(answer='I used a two-level cache.',questionNumber=1))
    assert (second['asked'],second['answered'])==(2,1)
    reloaded=InterviewService(store,service.read_document,model)
    assert reloaded.get(p,identity)['messages'][2]['content']=='I used a two-level cache.'
    final=reloaded.answer(p,identity,InterviewAnswer(answer='I tested rollback and retries.',questionNumber=2))
    assert final['status']=='completed' and final['answered']==2 and final['report']
    assert reloaded.report(p,identity)['report']==final['report']
    assert len(model.calls)==3
    assert document['content'] in str(model.calls[0])
    assert 'never-send-this-token-to-model' not in str(model.calls)
    assert len(service.list(p))==1
    stored=json.loads(store.redis.get(store.key('interview',identity)))
    assert document['content'] not in str(stored)


@pytest.mark.parametrize('operation',['get','answer','report'])
def test_other_user_cannot_read_continue_or_finish_an_interview(setup,operation):
    service,_,p,model,_,_=setup
    identity=start(service,p)['interviewId'];other=p.model_copy(update={'user_id':'8'})
    with pytest.raises(PermissionError):
        if operation=='answer':service.answer(other,identity,InterviewAnswer(answer='spoofed',questionNumber=1))
        else:getattr(service,operation)(other,identity)
    assert len(model.calls)==1
    assert service.list(other)==[]


def test_late_duplicate_answer_cannot_advance_another_question(setup):
    service,_,p,model,_,_=setup;identity=start(service,p)['interviewId']
    answer=InterviewAnswer(answer='My actual answer',questionNumber=1)
    service.answer(p,identity,answer)
    with pytest.raises(ValueError,match='题号'):service.answer(p,identity,answer)
    assert service.get(p,identity)['answered']==1
    assert len(model.calls)==2


def test_resumed_interview_rechecks_resume_permission_and_version(setup):
    service,_,p,model,document,allowed=setup;identity=start(service,p)['interviewId']
    allowed.clear()
    with pytest.raises(PermissionError):service.get(p,identity)
    allowed.add('7');document['version']=3
    with pytest.raises(ValueError,match='版本'):service.answer(p,identity,InterviewAnswer(answer='answer',questionNumber=1))
    assert len(model.calls)==1


def test_empty_resume_or_missing_scope_cannot_start_a_fake_interview(setup):
    service,store,p,model,document,_=setup
    with pytest.raises(PermissionError):start(service,p.model_copy(update={'scopes':{'agent:run'}}))
    document['content']=''
    with pytest.raises(ValueError,match='正文'):start(service,p)
    assert model.calls==[] and store.conversations(p.user_id)==[]


def test_model_failure_keeps_the_same_question_and_can_be_retried(setup):
    service,_,p,model,_,_=setup;identity=start(service,p)['interviewId']
    model.error=True
    with pytest.raises(RuntimeError,match='offline model'):service.answer(p,identity,InterviewAnswer(answer='answer',questionNumber=1))
    unchanged=service.get(p,identity)
    assert unchanged['answered']==0 and len(unchanged['messages'])==2
    model.error=False
    assert service.answer(p,identity,InterviewAnswer(answer='answer',questionNumber=1))['answered']==1


def test_user_can_end_early_and_receive_a_report_from_actual_history(setup):
    service,_,p,model,_,_=setup;identity=start(service,p)['interviewId']
    result=service.report(p,identity)
    assert result['status']=='completed' and result['answered']==0
    assert 'Describe your cache project.' in str(model.calls[-1])
    with pytest.raises(ValueError,match='结束'):service.answer(p,identity,InterviewAnswer(answer='late',questionNumber=1))


def test_interview_history_cannot_be_read_through_unscoped_general_chat_paths(setup):
    service,store,p,_,_,allowed=setup;identity=start(service,p)['interviewId']
    allowed.clear()
    with pytest.raises(PermissionError):service.get(p,identity)
    with pytest.raises(KeyError):store.conversation(identity,p.user_id)
    assert store.conversations(p.user_id)==[]


def test_expired_answer_lease_cannot_overwrite_a_completed_report(setup):
    from concurrent.futures import ThreadPoolExecutor
    from threading import Event
    import time
    service,store,p,model,_,_=setup;identity=start(service,p)['interviewId']
    started=Event();release=Event();original=model.chat
    def slow_answer(messages):
        if '点评刚才' in messages[-1]['content']:
            started.set();assert release.wait(5)
            return 'Late answer must not overwrite the final report'
        return original(messages)
    model.chat=slow_answer
    with ThreadPoolExecutor(max_workers=1) as pool:
        pending=pool.submit(service.answer,p,identity,InterviewAnswer(answer='Actual answer',questionNumber=1))
        assert started.wait(5)
        store.redis.pexpire(store.key('interview-lock',identity),1)
        time.sleep(.02)
        try:completed=service.report(p,identity)
        finally:release.set()
        failure=pending.exception(timeout=5)
    actual=service.get(p,identity)
    assert actual['status']=='completed' and actual['report']==completed['report']
    assert isinstance(failure,ValueError)
