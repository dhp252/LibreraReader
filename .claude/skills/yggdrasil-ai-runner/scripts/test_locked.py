# python3 -I test_locked.py   (no server, no network)
import os, sys, unittest
sys.dont_write_bytecode = True
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from locked import is_locked

def preq(state='ready', **reader):
    q = dict(q='?', options=['a', 'b', 'c', 'd'], answer=2, guess=-1, own='', confidence=-1, skipped=False, found=0)
    return dict(title='One', state=state, layout='', locked=0, questions=[dict(q), dict(q, **reader), dict(q)], t=1)

class LockedTest(unittest.TestCase):
    def test_questions_nobody_touched_can_be_replaced(self):
        self.assertFalse(is_locked(preq()))
        self.assertFalse(is_locked(dict(title='One', state='offered', layout='', locked=0, questions=[], t=1)))

    def test_a_declined_chapter_stays_declined(self):
        # as the app writes it (PreQ.DECLINED): a state, not a key
        self.assertTrue(is_locked(dict(title='One', state='declined', layout='', locked=0, questions=[], t=1)))

    def test_locked_in_answers_stay(self):
        self.assertTrue(is_locked(preq('locked')))
        self.assertTrue(is_locked(dict(preq(), locked=1763520000000)))

    def test_answers_not_locked_in_yet_stay(self):
        for reader in (dict(guess=0), dict(guess=3), dict(own='about half'), dict(skipped=True),
                       dict(confidence=0), dict(found=1763520000000)):
            self.assertTrue(is_locked(preq(**reader)), reader)

    def test_a_removed_item_stays_removed(self):
        self.assertTrue(is_locked({'del': 1763520000000, 't': 1763520000000}))

    def test_other_items_and_odd_shapes(self):
        self.assertFalse(is_locked(dict(ideas=1, ratings=[dict(id=3, rating='strong')], t=1)))
        self.assertFalse(is_locked(dict(notes=[dict(quote='x')], questions=None)))
        self.assertFalse(is_locked(dict(questions=['x', dict(guess=None, confidence=None, found=None)])))
        self.assertFalse(is_locked(None))

if __name__ == '__main__':
    unittest.main()
