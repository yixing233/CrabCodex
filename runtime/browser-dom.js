(function (request) {
  try {
    const tidy = value => String(value || '').replace(/\s+/g, ' ').trim();
    const name = element => tidy(element.getAttribute('aria-label') ||
      (element.getAttribute('aria-labelledby') || '').split(/\s+/).map(id => element.ownerDocument.getElementById(id)?.innerText || '').join(' ') ||
      [...(element.labels || [])].map(label => label.innerText).join(' ') || element.getAttribute('placeholder') ||
      element.getAttribute('alt') || element.getAttribute('title') || element.innerText ||
      (element.type === 'password' ? '' : element.getAttribute('value'))).slice(0, 200);
    const fingerprint = element => [element.tagName, element.getAttribute('role'), element.getAttribute('type'),
      element.id, element.getAttribute('href'), name(element)].join('|');
    const visible = element => {
      const style = element.ownerDocument.defaultView.getComputedStyle(element);
      return element.getClientRects().length > 0 && style.display !== 'none' && style.visibility !== 'hidden' && !element.closest('[inert]');
    };
    const hitTarget = (element, x, y) => {
      for (let node = element; node;) {
        const root = node.getRootNode();
        const hit = root.elementFromPoint(x, y);
        if (!hit || !(hit === node || node.contains(hit))) throw new Error('Element is covered by another element. Read a new snapshot.');
        node = root.host;
      }
    };
    if (request.action === 'snapshot') {
      const registry = { id: request.snapshot_id, url: location.href, refs: new Map() };
      const elements = [], frames = [], texts = [];
      let truncated = false;
      const visit = (document, frame = '', offsetX = 0, offsetY = 0, depth = 0) => {
        if (depth > 4) return;
        texts.push((frame ? `[Frame ${frame}]\n` : '') + (document.body?.innerText || ''));
        const selector = 'a[href],button,input,textarea,select,summary,[role],[contenteditable="true"],[tabindex]';
        const candidates = [];
        const roots = [];
        const collect = (root, level = 0) => {
          roots.push(root);
          candidates.push(...root.querySelectorAll(selector));
          if (level >= 6) return;
          for (const host of root.querySelectorAll('*')) if (host.shadowRoot) {
            texts.push(host.shadowRoot.textContent || '');
            collect(host.shadowRoot, level + 1);
          }
        };
        collect(document);
        for (const element of candidates) {
          if (!visible(element)) continue;
          if (elements.length >= request.max_elements) { truncated = true; break; }
          const ref = `r${elements.length + 1}`;
          const rect = element.getBoundingClientRect();
          const tag = element.tagName.toLowerCase(), type = element.getAttribute('type') || '';
          const role = element.getAttribute('role') || (tag === 'a' ? 'link' : tag === 'button' || tag === 'summary' ? 'button' :
            tag === 'select' ? 'combobox' : type === 'checkbox' ? 'checkbox' : type === 'radio' ? 'radio' :
            ['input', 'textarea'].includes(tag) || element.isContentEditable ? 'textbox' : tag);
          const item = { ref, role, name: name(element), tag, type, disabled: !!element.disabled,
            rect: { x: rect.x + offsetX, y: rect.y + offsetY, width: rect.width, height: rect.height } };
          if (frame) item.frame = frame;
          if (element.href) item.href = element.href;
          if ('value' in element && type !== 'password') item.value = String(element.value).slice(0, 500);
          if ('checked' in element) item.checked = !!element.checked;
          if (tag === 'select') item.options = [...element.options].slice(0, 50).map(option => ({ value: option.value, label: option.text, selected: option.selected }));
          elements.push(item);
          registry.refs.set(ref, { element, fingerprint: fingerprint(element), offsetX, offsetY });
        }
        for (const iframe of roots.flatMap(root => [...root.querySelectorAll('iframe')])) {
          const src = iframe.src || 'about:blank';
          try {
            const child = iframe.contentDocument;
            if (!child?.body) throw new Error('Cross-origin frame');
            const rect = iframe.getBoundingClientRect();
            frames.push({ url: src, accessible: true });
            visit(child, src, offsetX + rect.x + iframe.clientLeft, offsetY + rect.y + iframe.clientTop, depth + 1);
          } catch { frames.push({ url: src, title: iframe.title, accessible: false, hint: 'Use a screenshot and viewport coordinates for this frame.' }); }
        }
      };
      visit(document);
      window.__codexAndroidBrowser = registry;
      const text = texts.join('\n\n');
      return JSON.stringify({ snapshot_id: registry.id, url: location.href, title: document.title,
        viewport: { width: innerWidth, height: innerHeight, scroll_x: scrollX, scroll_y: scrollY },
        text: text.slice(0, request.max_chars), elements, frames, truncated: truncated || text.length > request.max_chars });
    }
    let target;
    if (request.ref) {
      const registry = window.__codexAndroidBrowser;
      if (!registry || registry.id !== request.snapshot_id || registry.url !== location.href) throw new Error('Snapshot expired. Read browser_snapshot again.');
      const entry = registry.refs.get(request.ref);
      if (!entry || !entry.element.isConnected || fingerprint(entry.element) !== entry.fingerprint) throw new Error('Element changed. Read browser_snapshot again.');
      target = entry.element;
      for (let child = target.ownerDocument; child !== document;) {
        const frame = child.defaultView?.frameElement;
        if (!frame?.isConnected || frame.contentDocument !== child) throw new Error('Frame changed. Read browser_snapshot again.');
        child = frame.ownerDocument;
      }
      if (!visible(target) || target.disabled) throw new Error('Element is hidden or disabled.');
    }
    if (request.action === 'click') {
      target.scrollIntoView({ block: 'center', inline: 'center', behavior: 'instant' });
      for (let frame = target.ownerDocument.defaultView.frameElement; frame; frame = frame.ownerDocument.defaultView.frameElement) {
        frame.scrollIntoView({ block: 'center', inline: 'center', behavior: 'instant' });
      }
      const rect = target.getBoundingClientRect();
      let x = rect.x + rect.width / 2, y = rect.y + rect.height / 2;
      hitTarget(target, x, y);
      for (let frame = target.ownerDocument.defaultView.frameElement; frame; frame = frame.ownerDocument.defaultView.frameElement) {
        const rect = frame.getBoundingClientRect(); x += rect.x + frame.clientLeft; y += rect.y + frame.clientTop;
        hitTarget(frame, x, y);
      }
      return JSON.stringify({ x, y });
    } else if (request.action === 'type') {
      if (!target || !(['INPUT', 'TEXTAREA', 'SELECT'].includes(target.tagName) || target.isContentEditable)) throw new Error('Choose an editable element.');
      if (target.readOnly) throw new Error('Element is read-only.');
      target.focus({ preventScroll: true });
      if (target.isContentEditable) target.textContent = request.append ? target.textContent + request.text : request.text;
      else {
        const prototype = target.ownerDocument.defaultView[target.tagName === 'TEXTAREA' ? 'HTMLTextAreaElement' : target.tagName === 'SELECT' ? 'HTMLSelectElement' : 'HTMLInputElement'].prototype;
        Object.getOwnPropertyDescriptor(prototype, 'value').set.call(target, request.append ? target.value + request.text : request.text);
      }
      target.dispatchEvent(new InputEvent('input', { bubbles: true, inputType: 'insertText', data: request.text }));
      target.dispatchEvent(new Event('change', { bubbles: true }));
    } else if (request.action === 'focus') {
      target?.focus({ preventScroll: true });
    } else if (request.action === 'scroll') {
      (target || window).scrollBy({ left: request.x, top: request.y, behavior: 'instant' });
    } else throw new Error('Unknown browser action.');
    return JSON.stringify({ ok: true });
  } catch (error) { return JSON.stringify({ error: String(error.message || error).slice(0, 500) }); }
})
