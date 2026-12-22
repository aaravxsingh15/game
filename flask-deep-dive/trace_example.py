# trace_example.py - follow one HTTP request through the Flask codebase
import os
import sys

from flask import Flask, request

app = Flask(__name__)


@app.after_request
def add_header(response):
    response.headers["X-Traced-By"] = "deep-dive"
    return response


@app.route("/hello/<name>")
def hello(name):
    return {"message": f"Hello, {name}!", "path": request.path}


# Print every Flask function on the request path as it is called
WATCH = {
    "__call__", "wsgi_app", "request_context", "from_environ", "push",
    "match_request", "full_dispatch_request", "preprocess_request",
    "dispatch_request", "hello", "finalize_request", "make_response",
    "process_response", "add_header", "pop",
}
depth = 0


def tracer(frame, event, arg):
    global depth
    code = frame.f_code
    is_flask = os.sep + "flask" + os.sep in code.co_filename
    if code.co_name in WATCH and (is_flask or code.co_name in ("hello", "add_header")):
        if event == "call":
            where = os.path.basename(code.co_filename)
            print(f"{'  ' * depth}-> {where}:{code.co_firstlineno}  {code.co_name}()")
            depth += 1
        elif event == "return":
            depth -= 1


client = app.test_client()
print("=== Call trace for GET /hello/Aarav ===")
sys.setprofile(tracer)
r = client.get("/hello/Aarav")
sys.setprofile(None)

print("\n=== Result ===")
print("URL rule     :", app.url_map._rules_by_endpoint["hello"][0].rule)
print("Status Code  :", r.status)
print("Content-Type :", r.headers["Content-Type"])
print("X-Traced-By  :", r.headers["X-Traced-By"])
print("Body (JSON)  :", r.get_json())
