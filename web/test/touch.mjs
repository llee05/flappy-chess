import assert from 'node:assert/strict';

/** Actual Chromium touch contacts, including simultaneous fingers and cancellation. */
export function touchControls(page) {
  const contacts = new Map();
  const dispatch = type => page.send('Input.dispatchTouchEvent', { type, touchPoints: [...contacts.values()] });
  const down = async (selector, id = 1) => {
    const point = await page.evaluate(`(() => {
      const button = document.querySelector(${JSON.stringify(selector)});
      if (!button || button.disabled) return null;
      const rect = button.getBoundingClientRect();
      const x = rect.x + rect.width / 2, y = rect.y + rect.height / 2;
      return rect.width && rect.height && button.contains(document.elementFromPoint(x, y)) ? {x, y} : null;
    })()`);
    assert(point, `Expected an enabled touch target: ${selector}`);
    contacts.set(id, { ...point, id });
    await dispatch('touchStart');
  };
  // A contact at a fixed point, for touches that begin before a control appears there.
  const downAt = async (point, id = 1) => {
    contacts.set(id, { x: point.x, y: point.y, id });
    await dispatch('touchStart');
  };
  const up = async (id = 1) => {
    contacts.delete(id);
    await dispatch('touchEnd');
  };
  return {
    down, downAt, up,
    async tap(selector) {
      await down(selector);
      // Keep the contact alive for a frame, as a real tap does. Back-to-back
      // CDP events can be coalesced before Chromium dispatches pointerdown.
      await new Promise(resolve => setTimeout(resolve, 50));
      await up();
    },
    async cancel() { contacts.clear(); await dispatch('touchCancel'); }
  };
}
