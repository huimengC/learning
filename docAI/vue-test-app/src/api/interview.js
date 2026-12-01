// Dify interview conversation actions, using the existing authenticated API client.
import request from '../utils/request'

export const interviewApi = {
    list: () => request.get('/v1/agent/interviews'),
    start: data => request.post('/v1/agent/interviews', data),
    get: id => request.get(`/v1/agent/interviews/${encodeURIComponent(id)}`),
    answer: (id, data) => request.post(`/v1/agent/interviews/${encodeURIComponent(id)}/answers`, data),
    report: id => request.post(`/v1/agent/interviews/${encodeURIComponent(id)}/report`)
}
