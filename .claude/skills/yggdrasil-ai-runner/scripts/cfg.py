# Where the app's synced folder is. Override with env YGG_ROOT (rclone path) and YGG_PROFILE.
import os
ROOT = os.environ.get('YGG_ROOT', 'koofr:Yggdrasil')
PROF = os.environ.get('YGG_PROFILE', 'profile.Librera')
MODEL = 'Claude (outside the app)'
# Where each kind of file is in the profile. Since 2026-12-07 every AI result is under ai/:
# the assist file moved from assist/ to ai/assist/. Until every phone has the newer app, a book's
# assist file may still be in the old place: read it from there when the new place has none,
# always write the new place (the app merges an old copy into it item by item, newer t wins).
DIR = {'ai': 'ai', 'assist': 'ai/assist'}
OLD_DIR = {'assist': 'assist'}
def places(kind):
    return [DIR[kind]] + ([OLD_DIR[kind]] if kind in OLD_DIR else [])
FEATURES = ['summary', 'book', 'highlights', 'skeleton', 'preq', 'xray', 'updated']
