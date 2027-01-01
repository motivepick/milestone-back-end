# Performance Checks

Scripts to measure how fast the back end and the web app respond. They are not part of the build, run them by hand
before and after a change that may affect performance. Results of past measurements are in
[issue #29](https://github.com/motivepick/milestone-back-end/issues/29).

Each script logs in as a new temporary user and logs out at the end, which deletes the user with its tasks.

## Setup

```shell
cd perf
python3 -m pip install -r requirements.txt
python3 -m playwright install --only-shell chromium
```

`playwright` is only needed for `page_load.py`.

## API Response Times

```shell
python3 api_timings.py https://milestone.yaskovdev.com/api
```

Prints the median and the minimum response time of the main endpoints, including closing and reopening a task. Pass
several URLs to compare deployments side by side, for example an old and a new App Service. They must share the
database and the JWT key, since the script logs in only via the first URL. Measure from the place where the users are:
the network round trip is part of every number, so compare `/actuator/health` (no database access) with the rest.

The first requests after a deploy or a restart are slow because of the JIT, `--warmup` rounds are run before measuring.

## SQL Statements Per Request

```shell
python3 sql_count.py -v
```

Counts the statements (including `BEGIN` and `COMMIT`) that each request runs. Works only locally against the
PostgreSQL container from the main [README](../README.md): it temporarily turns on `log_statement = 'all'` and reads
`docker logs`. Since the log is shared, other traffic to the database at the same time adds to the count.

## Page Load

```shell
python3 page_load.py --web https://milestone.yaskovdev.com --api https://milestone.yaskovdev.com/api --screenshots /tmp/page-load
```

Opens the web app on an emulated slow network (`--latency`, `--kbps`) and prints what is on the screen every time it
changes: navigation, skeleton, spinner, tasks. It loads the page twice, with the local cache of the last seen tasks and
without it.
