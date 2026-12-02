"""OTel official basic_tracer + actual local OTLP HTTP receiver, no external telemetry."""

from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from threading import Thread

from opentelemetry.proto.collector.trace.v1.trace_service_pb2 import ExportTraceServiceRequest


def test_real_otlp_export_contains_service_and_span_without_bearer():
    from learning_agent.observability import tracer_provider

    payloads = []

    class Receiver(BaseHTTPRequestHandler):
        def do_POST(self):
            payloads.append(self.rfile.read(int(self.headers["Content-Length"])))
            self.send_response(200)
            self.end_headers()

        def log_message(self, *args):
            pass

    receiver = ThreadingHTTPServer(("127.0.0.1", 0), Receiver)
    thread = Thread(target=receiver.serve_forever, daemon=True)
    thread.start()
    provider = tracer_provider("offline-agent", f"http://127.0.0.1:{receiver.server_port}/v1/traces")
    try:
        with provider.get_tracer(__name__).start_as_current_span("agent.tool.shop.detail"):
            pass
        assert provider.force_flush(timeout_millis=5000)
        export = ExportTraceServiceRequest.FromString(payloads[0])
        resource = export.resource_spans[0]
        assert any(
            a.key == "service.name" and a.value.string_value == "offline-agent" for a in resource.resource.attributes
        )
        assert resource.scope_spans[0].spans[0].name == "agent.tool.shop.detail"
        assert b"Bearer" not in payloads[0]
    finally:
        provider.shutdown()
        receiver.shutdown()
        receiver.server_close()
        thread.join()
