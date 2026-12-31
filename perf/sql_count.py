"""Counts SQL statements that the back end runs per request. Local only: needs the PostgreSQL Docker container from the README."""
import argparse
import re
import subprocess
import time

from common import first_inbox_task_id, temporary_user


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--api', default='http://localhost:8080')
    parser.add_argument('--container', default='db', help='PostgreSQL Docker container (default: %(default)s)')
    parser.add_argument('--db-user', default='postgres')
    parser.add_argument('-v', '--verbose', action='store_true', help='print the statements')
    args = parser.parse_args()
    api = args.api.rstrip('/')

    def psql(sql):
        subprocess.run(['docker', 'exec', args.container, 'psql', '-U', args.db_user, '-qc', sql], check=True, capture_output=True)

    with temporary_user(api) as session:
        task_id = first_inbox_task_id(session, api)
        requests = [
            ('GET /user', lambda: session.get(f'{api}/user')),
            ('GET /task-lists/INBOX', lambda: session.get(f'{api}/task-lists/INBOX?offset=0&limit=40')),
            ('GET /schedule', lambda: session.get(f'{api}/schedule')),
            ('PUT /tasks/{id}/closing', lambda: session.put(f'{api}/tasks/{task_id}/closing')),
            ('PUT /tasks/{id}/reopen', lambda: session.put(f'{api}/tasks/{task_id}/reopen')),
            ('POST /tasks', lambda: session.post(f'{api}/tasks', json={'name': 'SQL count'})),
            ('POST /orders', lambda: session.post(f'{api}/orders', json={'taskId': task_id, 'sourceListId': 'INBOX', 'destinationListId': 'INBOX', 'sourceIndex': 0, 'destinationIndex': 1})),
        ]
        psql("ALTER SYSTEM SET log_statement = 'all'")
        psql('SELECT pg_reload_conf()')
        try:
            since = time.strftime('%Y-%m-%dT%H:%M:%S', time.gmtime(time.time() - 2))
            for name, request in requests:
                psql(f"SELECT 'MARK {name}'")
                status = request().status_code
                if status >= 400:
                    raise RuntimeError(f'{name} returned {status}')
            psql("SELECT 'MARK END'")
            time.sleep(0.5)
            log = subprocess.run(['docker', 'logs', '--since', since, args.container], capture_output=True, text=True).stderr
        finally:
            psql('ALTER SYSTEM RESET log_statement')
            psql('SELECT pg_reload_conf()')

    statements = parse(log)
    for name, _ in requests:
        print(f'{name:28s} {len(statements.get(name, [])):3d}')
        if args.verbose:
            for statement in statements.get(name, []):
                print('    ', statement[:160])


def parse(log):
    statements = {}
    current = None
    for line in log.splitlines():
        mark = re.search(r"statement: SELECT 'MARK ([^']+)'", line)
        if mark:
            current = mark.group(1)
            statements[current] = []
            continue
        statement = re.search(r'(?:execute [^:]*|statement): (.*)', line)
        if current and current != 'END' and statement:
            statements[current].append(statement.group(1))
    return statements


if __name__ == '__main__':
    main()
