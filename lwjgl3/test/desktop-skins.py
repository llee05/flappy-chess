"""Interactive native skin check. Run on a private 1280×900 X11 display with python-xlib
and ImageMagick. Pass the installDist launcher path and a directory for PNG evidence.
"""
import json
import os
from contextlib import contextmanager
from pathlib import Path
import subprocess
import sys
import tempfile
import time
import xml.etree.ElementTree as ET

from Xlib import X, XK, display
from Xlib.ext import xtest


launcher, evidence = (Path(arg).resolve() for arg in sys.argv[1:])
screen = display.Display()
root = screen.screen().root


def key(name):
    code = screen.keysym_to_keycode(XK.string_to_keysym(name))
    xtest.fake_input(screen, X.KeyPress, code)
    xtest.fake_input(screen, X.KeyRelease, code)
    screen.sync()
    time.sleep(.1)


def click(window, world_x, world_y):
    pos = root.translate_coords(window, 0, 0)
    # The 1600×800 world is letterboxed in the launcher's 1200×800 window.
    xtest.fake_input(screen, X.MotionNotify, x=int(pos.x + world_x * .75),
                     y=int(pos.y + 700 - world_y * .75))
    xtest.fake_input(screen, X.ButtonPress, 1)
    xtest.fake_input(screen, X.ButtonRelease, 1)
    screen.sync()
    time.sleep(.15)


def capture(window, name):
    path = evidence / (name + '.png')
    subprocess.run(['import', '-silent', '-window', hex(window.id), str(path)], check=True)
    return path


def crimson(path, region):
    rgb = subprocess.check_output(['magick', str(path), '-crop', region, '-depth', '8', 'rgb:-'])
    return sum(rgb[i:i + 3] == b'\xaa\x45\x40' for i in range(0, len(rgb), 3))


def birds(window, name):
    time.sleep(1.5)  # Allow gravity to settle each bird on its back rank.
    path = capture(window, name)
    counts = [crimson(path, f'200x60+500+{y}') for y in (160, 600)]
    print(name, 'Black and White scarf pixels', counts, flush=True)
    return counts


def preview(window, name):
    return crimson(capture(window, name), '24x24+445+568')


@contextmanager
def game(profile, log):
    process = subprocess.Popen([launcher], cwd=profile, stdout=log, stderr=subprocess.STDOUT,
                               env={**os.environ, 'JAVA_OPTS': f'-Xmx192m -Duser.home={profile}'})
    try:
        for _ in range(150):
            if process.poll() is not None:
                raise RuntimeError('Native launcher exited during startup. See launcher.log')
            for window in root.query_tree().children:
                if window.get_wm_name() == 'Flappy Chess' and window.get_attributes().map_state == X.IsViewable:
                    window.set_input_focus(X.RevertToParent, X.CurrentTime)
                    screen.sync()
                    time.sleep(1)
                    yield window
                    key('Escape')
                    assert process.wait(timeout=10) == 0
                    return
            time.sleep(.1)
        raise RuntimeError('The game window did not appear')
    finally:
        if process.poll() is None:
            process.kill()
            process.wait()


evidence.mkdir(parents=True, exist_ok=True)
with tempfile.TemporaryDirectory() as folder, (evidence / 'launcher.log').open('w') as log:
    profile = Path(folder)
    prefs = profile / '.prefs/flappy-chess-settings'
    prefs.parent.mkdir()
    record = {'schema': 1, 'medals': {}, 'achievements': ['FIRST_FLIGHT', 'ONLINE_MATCH']}
    prefs.write_text('<?xml version="1.0" encoding="UTF-8"?>'
                     '<!DOCTYPE properties SYSTEM "http://java.sun.com/dtd/properties.dtd">'
                     '<properties><entry key="progress.v1">' + json.dumps(record) + '</entry></properties>')

    def saved():
        return {entry.get('key'): entry.text for entry in ET.parse(prefs).getroot().findall('entry')}

    with game(profile, log) as window:
        classic_preview = preview(window, '01-keyboard-setup-classic')
        key('Down')
        key('Down')
        key('Left')  # Five minutes to one minute for a genuine timeout.
        for _ in range(4):
            key('Down')
        key('Right')
        scarf_preview = preview(window, '02-keyboard-setup-scarf')
        assert scarf_preview > classic_preview
        key('Return')
        first = birds(window, '03-keyboard-start-scarf')
        assert saved()['skin.equipped'] == 'SCARF'
        time.sleep(60)
        capture(window, '04-game-over')
        key('x')
        swapped = birds(window, '05-swap-scarf')

    with game(profile, log) as window:
        assert preview(window, '06-restarted-setup-scarf') == scarf_preview
        click(window, 800, 290)
        relaunched = birds(window, '07-mouse-start-scarf')

    with game(profile, log) as window:
        for _ in range(2):  # SCARF → BOWTIE → CLASSIC.
            click(window, 800, 160)
        assert preview(window, '08-mouse-setup-classic') == classic_preview
        click(window, 800, 290)
        classic = birds(window, '09-mouse-start-classic')
        assert saved()['skin.equipped'] == 'CLASSIC'

    with game(profile, log) as window:
        assert preview(window, '10-restarted-setup-classic') == classic_preview
        key('Down')
        key('Down')
        key('Left')
        click(window, 800, 160)
        click(window, 800, 290)
        mouse = birds(window, '11-mouse-picked-scarf')
        assert saved()['skin.equipped'] == 'SCARF'
        time.sleep(60)
        key('r')
        assert birds(window, '12-keep-colors-scarf') == first

    with game(profile, log) as window:
        assert preview(window, '13-restarted-mouse-selection') == scarf_preview
        key('Return')
        assert birds(window, '14-restarted-mouse-selection-in-play') == first

    assert json.loads(saved()['progress.v1']) == record
    assert first[1] > classic[1] and first[0] == classic[0], (first, classic)
    assert swapped[0] > classic[0] and swapped[1] == classic[1], (swapped, classic)
    assert relaunched == first and mouse == first, (first, relaunched, mouse)
