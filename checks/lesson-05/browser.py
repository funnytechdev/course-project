"""Run in the test Compose project only. Never print HTTP bodies or login data."""
import json
import os
from pathlib import Path
import re
import sys
import time
from urllib.parse import urlsplit
from uuid import UUID, uuid4

from playwright.sync_api import expect, sync_playwright

FIXTURE = os.environ["MODE"] == "fixture"
CORS = sys.argv[1] == "cors"
SITE = "http://127.0.0.1:5173"
API = ("http://127.0.0.1:8080" if CORS else SITE) + "/api/v1"
CONTROL = json.loads(Path("/controls.json").read_text())["model_control_observed"]
CV, JOB = CONTROL["request"]["resume_text"], CONTROL["request"]["vacancy_text"]
EMAIL = "learner-a@example.invalid"
PASSWORD = os.environ["SEED_PASSWORD"]
MARK = uuid4().hex
FILE = f"doc-{MARK}.txt"
secrets = [MARK, FILE, EMAIL, PASSWORD, CV, "edu_session=", "change-me-local-only",
           '"resume_text":', '"vacancy_text":', '"password":', "-----WebKitFormBoundary"]
console, requests, errors, traces = [], [], [], {}


def signal(name):
    Path("/tmp", name).touch()


def wait(name):
    for _ in range(600):
        if Path("/tmp", name).exists():
            return
        time.sleep(0.5)
    raise RuntimeError(f"No signal {name}")


def login(browser):
    page = browser.new_page()
    page.on("console", lambda msg: console.append(msg.text))
    page.on("pageerror", lambda _: errors.append("page error"))
    page.on("request", lambda r: requests.append(r.url))
    page.goto(SITE)
    page.get_by_test_id("email").fill(EMAIL)
    page.get_by_test_id("password").fill(PASSWORD)
    with page.expect_response(API + "/auth/login") as logged:
        page.get_by_test_id("login").click()
    assert logged.value.status == 200
    verify_headers(logged.value)
    expect(page.get_by_test_id("new-analysis")).to_be_visible()
    cookie = next(c for c in page.context.cookies() if c["name"] == "edu_session")
    assert cookie["httpOnly"]
    secrets.append(cookie["value"])
    return page


def verify_headers(response):
    cid = response.request.headers["x-correlation-id"]
    assert UUID(cid).version == 4 and response.headers["x-correlation-id"] == response.headers["x-request-id"] == cid
    if CORS:
        assert response.headers["access-control-allow-origin"] == SITE
        assert response.headers["access-control-allow-credentials"] == "true"
        assert "origin" in response.headers["vary"].lower()
    return cid


def history(page):
    response = page.request.get(API + "/analyses")
    assert response.status == 200
    return response.json()["items"]


def form(page):
    page.get_by_test_id("new-analysis").click()
    page.locator('input[type="file"]').set_input_files(
        {"name": FILE, "mimeType": "text/plain", "buffer": CV.encode()})
    page.get_by_test_id("vacancy").fill(JOB)
    expect(page.get_by_test_id("create")).to_be_enabled()


def score(page):
    expect(page.get_by_test_id("score")).to_have_text("100 из 100")
    expect(page.get_by_test_id("analysis-result")).to_contain_text("score-v1")


def reopen(page, key):
    with page.expect_response(API + "/analyses/" + key) as detail:
        page.get_by_test_id("analysis-" + key).click()
    assert detail.value.json()["analysis_id"] == key
    score(page)


def submit(page, label, reason=None, retry=False):
    before = history(page)
    button = page.get_by_test_id("create")
    value = page.get_by_test_id("vacancy").input_value()
    # Record even very short loading states without slowing the model down.
    page.evaluate("""() => {
        window.waited = false;
        window.watcher = new MutationObserver(() => {
            if (document.querySelector('.cv-pending') && document.querySelector('[data-testid=create]:disabled'))
                window.waited = true;
        });
        window.watcher.observe(document.body, {subtree:true, childList:true, attributes:true});
    }""")
    with page.expect_response(lambda r: r.url == API + "/analyses" and r.request.method == "POST") as result:
        (page.get_by_text("Повторить", exact=True) if retry else button).click()
    response = result.value
    data = response.json()
    cid = verify_headers(response)
    assert cid not in traces
    duration = round(response.request.timing["responseEnd"])
    assert "multipart/form-data; boundary=" in response.request.headers["content-type"]
    assert page.evaluate("() => {window.watcher.disconnect(); return window.waited}")
    after = history(page)
    attempts = 2 if reason in ("timeout", "unavailable") or label == "recover" else 1
    traces[cid] = (label, reason, attempts)
    if reason:
        assert response.status == 502 and data["error"]["code"] == "dependency_failed"
        assert response.headers["x-score-failure"] == reason, (label, response.headers["x-score-failure"])
        assert data["error"]["request_id"] == cid
        assert before == after
        alert = page.get_by_role("alert")
        expect(alert).to_contain_text(cid)
        expect(alert).to_contain_text({
            "timeout": "Не удалось дождаться оценки. Повторите позже",
            "invalid_response": "Не удалось прочитать оценку",
            "incomplete_response": "Получен неполный результат. Анализ не сохранён",
            "unavailable": "Сервис оценки временно недоступен",
        }[reason])
        expect(button).to_be_enabled()
        expect(page.locator(".cv-pending")).to_have_count(0)
        expect(page.get_by_test_id("vacancy")).to_have_value(value)
        expect(page.get_by_test_id("resume-file-name")).to_contain_text(FILE)
    else:
        assert response.status == 201 and data["result"] == {"score": CONTROL["expected_score"]}
        assert data["score_source"] == "score-v1" and after == [data, *before]
        score(page)
    print(label, cid, response.status, f"network_ms={duration} rows={len(before)}->{len(after)}")
    return data.get("analysis_id")


def measure(page):
    before = history(page)
    for i, size in enumerate([20, 50, 100, 500, 1000, 2048, 8192, 32768, 65536, 131072], 1):
        cv = ("cv" + MARK + "x" * size)[:size]
        job = "job" + MARK + "y" * (i * 50)
        cid = str(uuid4())
        response = page.request.post(API + "/analyses", headers={"X-Correlation-Id": cid},
                                     multipart={"resume_file": {"name": FILE, "mimeType": "text/plain",
                                                                "buffer": cv.encode()}, "vacancy_text": job})
        assert response.status == 201 and response.headers["x-correlation-id"] == cid
        traces[cid] = (f"M{i:02}/{size}/{len(job)}", None, 1)
    records = history(page)
    assert len(records) == len(before) + 10 and records[10:] == before
    # Two independent concurrent creates from one session, each with its own id.
    ids = [str(uuid4()), str(uuid4())]
    keys = page.evaluate("""async ([url, ids]) => Promise.all(ids.map(async (id, index) => {
        const form = new FormData();
        form.append('resume_file', new File(['pair' + index], 'pair.txt'));
        form.append('vacancy_text', 'parallel' + index);
        const r = await fetch(url, {method: 'POST', headers: {'X-Correlation-Id':id}, body:form});
        if (r.status !== 201 || r.headers.get('X-Correlation-Id') !== id) throw Error('parallel create');
        return (await r.json()).analysis_id;
    }))""", [API + "/analyses", ids])
    after = history(page)
    assert len(set(keys)) == 2 and {a["analysis_id"] for a in after[:2]} == set(keys) and after[2:] == records
    for cid in ids:
        traces[cid] = ("parallel", None, 1)


def audit():
    signal("audit")
    wait("check")
    logs = Path("/tmp/logs").read_text()
    assert not errors and all(urlsplit(url).hostname in ("127.0.0.1", "localhost") and urlsplit(url).port in (5173, 8080)
                              for url in requests if url.startswith("http"))
    assert not any(value in logs or any(value in msg for msg in console) for value in secrets), "unsafe log"
    for cid, (label, reason, attempts) in traces.items():
        lines = [line for line in logs.splitlines() if "correlation_id=" + cid in line]
        events = [dict(re.findall(r"(\w+)=([\w.-]+)", line)) for line in lines if "operation=createAnalysis" in line]
        stages = ["received"] + ["ds_call", "ds_result"] * attempts + ([] if reason else ["insert"]) + ["completed"]
        assert [e["stage"] for e in events] == stages, (label, "unexpected stages")
        results = [e for e in events if e["stage"] == "ds_result"]
        assert [int(r["attempt"]) for r in results] == list(range(1, attempts + 1))
        assert events[-1]["status"] == ("502" if reason else "201")
        assert results[-1].get("category") == reason
        if label == "recover":
            assert results[0]["status"] == "503"
        if FIXTURE:
            assert sum("fixture=score" in line for line in lines) == (0 if label == "offline" else attempts)
        ds_ms = ",".join(r["duration_ms"] for r in results)
        db_ms = "-" if reason else events[-2]["duration_ms"]
        print(label, cid, "ds_ms=" + ds_ms, "db_ms=" + db_ms, "total_ms=" + events[-1]["duration_ms"],
              "status=" + events[-1]["status"], "attempts=" + str(attempts), reason or "ok")
    print("PASS console, stdout, browser destinations, traces")
    for service in ("backend", "ds", "db", "frontend"):
        count = sum(s.lstrip().startswith(service + "-") and next(iter(traces)) in s for s in logs.splitlines())
        print(service, "lines with first ID:", count)


def run(browser):
    page = login(browser)
    if CORS:
        for origin, expected in [(SITE, 200), ("http://localhost:5173", 403)]:
            check = page.request.fetch(API + "/analyses", method="OPTIONS", headers={
                "Origin": origin, "Access-Control-Request-Method": "POST",
                "Access-Control-Request-Headers": "content-type,x-correlation-id"})
            assert check.status == expected
            if expected == 403:
                assert "access-control-allow-origin" not in check.headers
        visible = page.evaluate("""async url => {
            const r = await fetch(url, {credentials: 'include'});
            return [r.status, r.headers.get('X-Correlation-Id'), r.headers.get('X-Request-ID')];
        }""", API + "/me")
        assert visible[0] == 200 and visible[1] and visible[1] == visible[2]
        # A second, clean page has a different origin even on the same machine.
        foreign = browser.new_page()
        foreign.on("console", lambda msg: console.append(msg.text))
        foreign.on("request", lambda r: requests.append(r.url))
        foreign.goto("http://localhost:5173")
        assert foreign.evaluate("""async url => {
            try {
                await fetch(url, {credentials: 'include', headers: {'X-Correlation-Id': crypto.randomUUID()}});
                return false;
            } catch (e) { return e instanceof TypeError; }
        }""", API + "/me")
        foreign.close()
        form(page)
        if FIXTURE:
            page.get_by_test_id("vacancy").fill("two " + MARK)
            submit(page, "cors-invalid", "invalid_response")
            page.get_by_test_id("vacancy").fill(JOB)
        submit(page, "cors")
        page.get_by_test_id("analysis-result").get_by_text("К истории").click()
        form(page)
        aborted = []
        def lose_response(route):
            aborted.append(route.request.headers["x-correlation-id"])
            route.abort()

        page.route(API + "/analyses", lose_response)
        page.get_by_test_id("create").click()
        expect(page.get_by_role("alert")).to_contain_text("Перед повтором проверьте историю")
        assert len(aborted) == 1
        expect(page.get_by_role("alert")).to_contain_text(aborted[0])
        return

    assert not history(page)
    form(page)
    key = submit(page, "control")
    with page.expect_response(API + "/analyses/" + key):
        page.reload()
    score(page)
    page.get_by_test_id("analysis-result").get_by_text("К истории").click()
    reopen(page, key)
    page.get_by_test_id("analysis-result").get_by_text("К истории").click()
    form(page)
    signal("online")
    wait("offline")
    submit(page, "offline", "unavailable")
    other = login(browser)
    reopen(other, key)
    other.close()
    signal("failed")
    wait("retry")
    submit(page, "restored", retry=True)
    if FIXTURE:
        page.get_by_test_id("analysis-result").get_by_text("К истории").click()
        form(page)
        for case, reason in [("two", "invalid_response"), ("missing", "incomplete_response"),
                             ("slow", "timeout"), ("recover", None)]:
            page.get_by_test_id("vacancy").fill(case + " " + MARK)
            submit(page, case, reason)
    measure(page)


with sync_playwright() as pw:
    chromium = pw.chromium.launch()
    print("Chromium", chromium.version, sys.argv[1], os.environ["MODE"])
    run(chromium)
    chromium.close()
    audit()
