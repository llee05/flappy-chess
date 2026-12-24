// Invite sharing through the native share sheet, with copy fallbacks.
(() => {
  'use strict';

  // The page itself, without a room hash or query: results never carry room ids or names.
  const siteUrl = () => {
    const url = new URL('./', location.href);
    url.hash = '';
    url.search = '';
    return url.href;
  };

  /**
   * Native share sheet where available, then the clipboard, then a selected text field.
   * Resolves to 'shared', 'cancelled', 'copied' or 'manual' so callers can report each outcome.
   */
  async function share(payload, field, manualValue) {
    if (typeof navigator.share === 'function') {
      try {
        await navigator.share(payload);
        return 'shared';
      } catch (error) {
        if (error && error.name === 'AbortError') return 'cancelled';
      }
    }
    const copy = [payload.text, payload.url].filter(Boolean).join('\n');
    try {
      if (!navigator.clipboard?.writeText) throw new Error('Clipboard unavailable');
      await navigator.clipboard.writeText(copy);
      return 'copied';
    } catch { /* Clipboard permission is optional; fall back to manual copying. */ }
    if (field) {
      if (manualValue !== undefined) field.value = manualValue;
      field.hidden = false;
      field.focus();
      field.select();
    }
    return 'manual';
  }

  window.FlappySocial = { share, siteUrl };
})();
