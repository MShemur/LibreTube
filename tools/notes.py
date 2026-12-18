"""Write status / doneIn / reply into in-app notes (feedback/<id>.json, branch main of MShemur/libretube-feedback).
The app shows them: work = "in progress", done = "done in <doneIn>", no = "won't do", plus the reply.

<F> is a local clone of the feedback repo (default ../libretube-feedback next to this repo; cloned if missing).
Usage:
  python tools/notes.py work <id> [<id> ...]           -> status "work"
  python tools/notes.py no <id> "<reply>"               -> status "no" with a reply
  python tools/notes.py done "<doneIn>" <replies.json>  -> status "done"; replies.json = {"<id>": "<reply>", ...}
  python tools/notes.py show                            -> print all notes with status "new" or "work"
<id> is the file name without .json, e.g. 20261218-101500-android. doneIn e.g. "v32.1-msh.1007".
Set FEEDBACK_DIR to use another clone.
"""
import json, os, subprocess, sys

R = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
F = os.environ.get('FEEDBACK_DIR') or os.path.join(os.path.dirname(R), 'libretube-feedback')
ENV = dict(os.environ, GIT_TERMINAL_PROMPT='0', GCM_INTERACTIVE='never')


def g(*a):
    subprocess.run(['git', '-C', F] + list(a), check=True, env=ENV)


if not os.path.isdir(os.path.join(F, '.git')):
    subprocess.run(['git', 'clone', '-q', 'https://MShemur@github.com/MShemur/libretube-feedback.git', F],
                   check=True, env=ENV)
g('fetch', '-q', 'origin', 'main')
g('checkout', '-q', '-B', 'main', 'origin/main')

mode = sys.argv[1] if len(sys.argv) > 1 else 'show'
D = os.path.join(F, 'feedback')
if mode == 'show':
    for n in sorted(os.listdir(D)) if os.path.isdir(D) else []:
        if n.endswith('.json'):
            o = json.load(open(os.path.join(D, n), encoding='utf-8'))
            if o.get('status') in ('new', 'work'):
                print('==', n[:-5], o.get('status'), o.get('version'), o.get('model'), 'Android', o.get('android'))
                print(o.get('text', ''))
                if o.get('images'):
                    print('images:', ', '.join(os.path.join(F, p) for p in o['images']))
                if o.get('log'):
                    print('log: %d chars (python tools/notes.py log %s)' % (len(o['log']), n[:-5]))
    sys.exit(0)
if mode == 'log':
    print(json.load(open(os.path.join(D, sys.argv[2] + '.json'), encoding='utf-8')).get('log', ''))
    sys.exit(0)

U = {}
if mode == 'work':
    for n in sys.argv[2:]:
        U[n] = ('work', None, None)
elif mode == 'no':
    U[sys.argv[2]] = ('no', None, sys.argv[3])
elif mode == 'done':
    for n, r in json.load(open(sys.argv[3], encoding='utf-8')).items():
        U[n] = ('done', sys.argv[2], r)
else:
    sys.exit('mode: show | log | work | no | done')
for n, (st, d, r) in U.items():
    p = os.path.join(D, n + '.json')
    o = json.load(open(p, encoding='utf-8'))
    o['status'] = st
    if d:
        o['doneIn'] = d
    if r:
        o['reply'] = r
    open(p, 'w', encoding='utf-8', newline='\n').write(json.dumps(o, ensure_ascii=False, indent=2) + '\n')
g('add', 'feedback')
g('-c', 'user.name=MShemur', '-c', 'user.email=MShemur@users.noreply.github.com',
  'commit', '-q', '-m', 'feedback: status ' + mode)
g('push', '-q', 'origin', 'HEAD:main')
print('ok', mode, ', '.join(U))
