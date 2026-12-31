import statistics
import time
from contextlib import contextmanager

import requests


@contextmanager
def temporary_user(api):
    """Logs in as a new temporary user and deletes it (with its tasks) on exit."""
    session = requests.Session()
    response = session.get(f'{api}/temporary/login', allow_redirects=False)
    response.raise_for_status()
    token = session.cookies.get('Authorization')
    if not token:
        raise RuntimeError(f'{api}/temporary/login did not set the Authorization cookie')
    session.cookies.clear()
    session.headers['Cookie'] = f'Authorization={token}'
    try:
        yield session
    finally:
        session.get(f'{api}/logout', allow_redirects=False)


def first_inbox_task_id(session, api):
    response = session.get(f'{api}/task-lists/INBOX?offset=0&limit=40')
    response.raise_for_status()
    return response.json()['content'][0]['id']


def measure(request, times):
    durations = []
    status = None
    for _ in range(times):
        start = time.perf_counter()
        status = request().status_code
        durations.append((time.perf_counter() - start) * 1000)
    return status, statistics.median(durations), min(durations)
