"""Records what the web app shows while it loads (navigation, skeleton, tasks) on a slow network, with and without the local cache."""
import argparse
import time
from pathlib import Path

from playwright.sync_api import sync_playwright

STATE = """() => {
    const body = document.body
    if (!body) return 'no body'
    const opacity = e => e ? getComputedStyle(e.closest('.delayed-appear') || e).opacity : '-'
    const tasks = document.querySelectorAll('.task-container:not(.task-list-skeleton *)').length
    return `nav=${!!document.querySelector('.app-nav')} tasks=${tasks} skeleton=${opacity(document.querySelector('.task-list-skeleton'))}`
        + ` spinner=${opacity(document.querySelector('.spinner-grow'))} | ${body.innerText.replace(/\\n/g, ' ').slice(0, 50)}`
}"""


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--web', default='http://localhost:3000', help='web app URL (default: %(default)s)')
    parser.add_argument('--api', default='http://localhost:8080', help='back end URL, used to log out and delete the temporary user (default: %(default)s)')
    parser.add_argument('--path', default='/', help='page to load (default: %(default)s)')
    parser.add_argument('--latency', type=int, default=600, help='added round trip latency, ms (default: %(default)s)')
    parser.add_argument('--kbps', type=int, default=200, help='download speed, KiB/s (default: %(default)s)')
    parser.add_argument('--seconds', type=float, default=9, help='how long to observe each load (default: %(default)s)')
    parser.add_argument('--screenshots', type=Path, help='directory to save a screenshot on every state change')
    args = parser.parse_args()
    web = args.web.rstrip('/')
    if args.screenshots:
        args.screenshots.mkdir(parents=True, exist_ok=True)

    with sync_playwright() as playwright:
        browser = playwright.chromium.launch()
        context = browser.new_context(viewport={'width': 800, 'height': 700})
        page = context.new_page()
        page.goto(f'{web}/login')
        page.locator('a[href*="temporary/login"]').click()
        page.wait_for_selector('.task')
        if args.path != '/':
            page.goto(web + args.path)
            page.wait_for_selector('.task')
        time.sleep(1)

        cdp = context.new_cdp_session(page)
        cdp.send('Network.enable')
        cdp.send('Network.emulateNetworkConditions', {
            'offline': False, 'latency': args.latency, 'downloadThroughput': args.kbps * 1024, 'uploadThroughput': args.kbps * 512})

        for mode in ['with cache', 'without cache']:
            if mode == 'without cache':
                page.evaluate('() => localStorage.clear()')
            print(f'--- {mode}')
            start = time.time()
            page.goto(web + args.path, wait_until='commit')
            last = None
            index = 0
            while time.time() - start < args.seconds:
                state = page.evaluate(STATE)
                if state != last:
                    print(f'{time.time() - start:5.2f} s  {state}')
                    if args.screenshots:
                        page.screenshot(path=args.screenshots / f'{mode.replace(" ", "-")}-{index:02d}.png')
                        index += 1
                    last = state
                time.sleep(0.05)

        cdp.send('Network.emulateNetworkConditions', {'offline': False, 'latency': 0, 'downloadThroughput': -1, 'uploadThroughput': -1})
        context.request.get(f'{args.api.rstrip("/")}/logout', max_redirects=0)
        browser.close()


if __name__ == '__main__':
    main()
