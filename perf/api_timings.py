"""Measures response times of the main endpoints, optionally comparing several deployments side by side."""
import argparse
import statistics
import time

from common import first_inbox_task_id, measure, temporary_user

READS = ['/actuator/health', '/user', '/task-lists/INBOX?offset=0&limit=40', '/task-lists/CLOSED?offset=0&limit=40', '/schedule']


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('apis', nargs='+', help='base URLs; the first one is used to log in, so all of them must share the database and the JWT key')
    parser.add_argument('-n', type=int, default=25, help='requests per endpoint (default: %(default)s)')
    parser.add_argument('--warmup', type=int, default=2, help='full rounds to run before measuring, to warm up the JIT (default: %(default)s)')
    args = parser.parse_args()
    apis = [api.rstrip('/') for api in args.apis]

    with temporary_user(apis[0]) as session:
        task_id = first_inbox_task_id(session, apis[0])
        writes = [f'/tasks/{task_id}/closing', f'/tasks/{task_id}/reopen']

        def run_round(times):
            rows = []
            for path in READS:
                rows.append((f'GET {path}', [measure(lambda: session.get(api + path), times) for api in apis]))
            # Closing and reopening must alternate, so they are measured in pairs.
            pairs = [measure_pair(session, api, writes, times) for api in apis]
            for i, path in enumerate(writes):
                rows.append((f'PUT {path}', [pair[i] for pair in pairs]))
            return rows

        for _ in range(args.warmup):
            run_round(max(1, args.n // 5))
        rows = run_round(args.n)

    width = max(len(api) for api in apis) + 3
    print(f'{"median / min, ms":42s}' + ''.join(f'{api:>{width}s}' for api in apis))
    for name, results in rows:
        print(f'{name:42s}' + ''.join(f'{f"{status}  {median:5.0f} / {minimum:5.0f}":>{width}s}' for status, median, minimum in results))


def measure_pair(session, api, paths, times):
    durations = {path: [] for path in paths}
    statuses = {}
    for _ in range(times):
        for path in paths:
            start = time.perf_counter()
            statuses[path] = session.put(api + path).status_code
            durations[path].append((time.perf_counter() - start) * 1000)
    return [(statuses[path], statistics.median(durations[path]), min(durations[path])) for path in paths]


if __name__ == '__main__':
    main()
