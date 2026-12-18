"""Wait for the "Build MSH release" run of a commit: python tools/ci_wait.py <sha>
Prints "<conclusion> <release tag> <run url>"; the release tag is what goes into a note's doneIn.
On failure also prints the compiler annotations. The repo is public: no token needed (60 requests/hour)."""
import json, sys, time, urllib.request

REPO = 'https://api.github.com/repos/MShemur/LibreTube'


def get(url):
    req = urllib.request.Request(url, headers={'Accept': 'application/vnd.github+json', 'User-Agent': 'ci-wait'})
    return json.load(urllib.request.urlopen(req, timeout=30))


sha = sys.argv[1]
for _ in range(40):
    try:
        for x in get(REPO + '/actions/runs?per_page=5')['workflow_runs']:
            if x['head_sha'].startswith(sha) and x['status'] == 'completed':
                tag = ''
                if x['conclusion'] == 'success':
                    try:
                        tag = get(REPO + '/releases/latest')['tag_name']
                    except Exception:
                        pass
                print(x['conclusion'], tag, x['html_url'])
                if x['conclusion'] != 'success':
                    for job in get(x['jobs_url'])['jobs']:
                        for a in get(REPO + '/check-runs/%d/annotations' % job['id']):
                            print(a['message'][:400])
                sys.exit(0)
    except Exception:
        pass
    time.sleep(60)
print('timeout')
