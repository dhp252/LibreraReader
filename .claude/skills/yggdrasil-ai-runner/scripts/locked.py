# The items of an assist file that are the reader's own work: merge.py never replaces them, whatever
# the user approved (stricter than the app's reference/assist-file.md, which every agent reads).
FLAGS = ('del', 'declined', 'locked')  # removed; declined; when the guesses were locked in

def _answered(q):
    """A pre-question the reader did something with: a guess, words of their own, skipped, found."""
    if not isinstance(q, dict): return False
    return (_num(q, 'guess', -1) >= 0 or _num(q, 'confidence', -1) >= 0 or _num(q, 'found', 0) > 0
            or bool(q.get('own')) or bool(q.get('skipped')))

def _num(q, field, none):
    n = q.get(field)
    return n if isinstance(n, (int, float)) else none

def is_locked(v):
    if not isinstance(v, dict): return False
    if any(v.get(x) for x in FLAGS): return True
    if v.get('state') in ('declined', 'locked'): return True  # what the app writes for pre-questions
    return any(_answered(q) for q in v.get('questions') or [])
