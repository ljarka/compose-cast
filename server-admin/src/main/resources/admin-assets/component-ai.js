// AI-assisted custom component chat (Designer + JSON editor).
// Supports text prompts + inspiration image upload/paste (base64), server-side validation,
// Automatically applies valid AI suggestions into the Designer/JSON editor, with per-message undo.
(function () {
  const root = document.getElementById('ai-chat');
  if (!root) return;

  const id = root.dataset.id;
  const mode = root.dataset.mode || 'design'; // 'design' | 'json'
  const logEl = document.getElementById('ai-messages');
  const promptEl = document.getElementById('ai-prompt');
  const sendBtn = document.getElementById('ai-send');
  const clearBtn = document.getElementById('ai-clear');
  const fileEl = document.getElementById('ai-image');
  const previewWrap = document.getElementById('ai-image-preview');
  const previewImg = document.getElementById('ai-image-thumb');
  const removeImgBtn = document.getElementById('ai-image-remove');
  const statusEl = document.getElementById('ai-status');

  const history = [];
  let pendingImage = null; // { base64, mime, dataUrl }
  let busy = false;

  function currentJson() {
    if (mode === 'design' && window.composeCastDesigner && window.composeCastDesigner.definition) {
      return JSON.stringify(window.composeCastDesigner.definition(), null, 2);
    }
    const ta = document.getElementById('json');
    return ta ? ta.value : '';
  }

  function applyJsonToEditor(jsonText) {
    if (mode === 'design' && window.composeCastDesigner && window.composeCastDesigner.applyJson) {
      if (window.composeCastDesigner.applyJson(jsonText)) return true;
    }
    const ta = document.getElementById('json');
    if (ta) {
      ta.value = jsonText;
      ta.dispatchEvent(new Event('input', { bubbles: true }));
      return true;
    }
    return false;
  }

  function setPendingImage(file) {
    if (!file) return;
    if (!['image/png', 'image/jpeg', 'image/webp'].includes(file.type)) {
      statusEl.textContent = 'Only PNG, JPEG, or WebP images are supported.';
      statusEl.className = 'error help';
      return;
    }
    if (file.size > 5 * 1024 * 1024) {
      statusEl.textContent = 'Image must be at most 5 MB.';
      statusEl.className = 'error help';
      return;
    }
    const reader = new FileReader();
    reader.onload = () => {
      const dataUrl = String(reader.result || '');
      const comma = dataUrl.indexOf(',');
      if (comma < 0) return;
      pendingImage = { base64: dataUrl.slice(comma + 1), mime: file.type, dataUrl };
      previewImg.src = dataUrl;
      previewWrap.hidden = false;
      statusEl.textContent = '';
    };
    reader.readAsDataURL(file);
  }

  function clearPendingImage() {
    pendingImage = null;
    if (fileEl) fileEl.value = '';
    if (previewImg) previewImg.removeAttribute('src');
    if (previewWrap) previewWrap.hidden = true;
  }

  if (fileEl) {
    fileEl.addEventListener('change', () => setPendingImage(fileEl.files && fileEl.files[0]));
  }
  if (removeImgBtn) {
    removeImgBtn.addEventListener('click', clearPendingImage);
  }
  if (promptEl) {
    promptEl.addEventListener('paste', (e) => {
      const items = e.clipboardData && e.clipboardData.items;
      if (!items) return;
      for (const item of items) {
        if (item.type && item.type.startsWith('image/')) {
          setPendingImage(item.getAsFile());
          break;
        }
      }
    });
    promptEl.addEventListener('keydown', (e) => {
      if (e.key === 'Enter' && !e.shiftKey && !e.isComposing) {
        e.preventDefault();
        send();
      }
    });
  }

  function stripCodeFences(text) {
    return text.replace(/```(?:json)?\s*\n[\s\S]*?```/gi, '').trim();
  }

  function sameJson(left, right) {
    try {
      return JSON.stringify(JSON.parse(left)) === JSON.stringify(JSON.parse(right));
    } catch (_) {
      return false;
    }
  }

  function appendMessage(role, text, opts) {
    opts = opts || {};
    logEl.querySelectorAll('button.ai-undo').forEach((button) => { button.disabled = true; });
    const item = document.createElement('div');
    item.className = 'ai-msg ai-msg-' + role;

    if (opts.imageDataUrl) {
      const img = document.createElement('img');
      img.src = opts.imageDataUrl;
      img.alt = 'Inspiration image';
      img.className = 'ai-msg-img';
      item.appendChild(img);
    }

    const body = document.createElement('div');
    body.className = 'ai-msg-text';
    const summary = role === 'assistant' && opts.json ? (stripCodeFences(text) || 'Generated updated component JSON.') : text;
    body.textContent = summary;
    item.appendChild(body);

    if (opts.problems && opts.problems.length) {
      const errBox = document.createElement('div');
      errBox.className = 'ai-msg-problems';
      const title = document.createElement('p');
      title.className = 'error';
      title.style.margin = '6px 0 4px';
      title.textContent = 'Validation issues in generated JSON:';
      errBox.appendChild(title);
      const ul = document.createElement('ul');
      ul.className = 'problems';
      opts.problems.forEach((p) => {
        const li = document.createElement('li');
        const code = document.createElement('code');
        code.textContent = p;
        li.appendChild(code);
        ul.appendChild(li);
      });
      errBox.appendChild(ul);
      const fixBtn = document.createElement('button');
      fixBtn.type = 'button';
      fixBtn.className = 'chip';
      fixBtn.style.marginTop = '8px';
      fixBtn.textContent = 'Ask AI to fix';
      fixBtn.addEventListener('click', () => {
        promptEl.value = 'Fix these validation errors in the component JSON:\n- ' + opts.problems.join('\n- ');
        send();
      });
      errBox.appendChild(fixBtn);
      item.appendChild(errBox);
    } else if (opts.undoJson != null && opts.appliedJson != null) {
      const actions = document.createElement('div');
      actions.className = 'toolbar';
      actions.style.marginTop = '8px';
      actions.style.marginBottom = '0';
      const undoBtn = document.createElement('button');
      undoBtn.type = 'button';
      undoBtn.className = 'chip ai-undo';
      undoBtn.textContent = 'Wycofaj';
      undoBtn.addEventListener('click', () => {
        if (!sameJson(currentJson(), opts.appliedJson)) {
          statusEl.textContent = 'This component changed since this suggestion. Undo newer changes first.';
          statusEl.className = 'error help';
          return;
        }
        if (!applyJsonToEditor(opts.undoJson)) {
          statusEl.textContent = 'Could not restore the previous component state.';
          statusEl.className = 'error help';
          return;
        }
        undoBtn.disabled = true;
        undoBtn.textContent = 'Wycofano ✓';
        statusEl.textContent = '';
      });
      actions.appendChild(undoBtn);
      item.appendChild(actions);
    }

    logEl.appendChild(item);
    logEl.scrollTop = logEl.scrollHeight;
  }

  async function send() {
    if (busy) return;
    const text = (promptEl.value || '').trim();
    if (!text && !pendingImage) return;

    const msg = {
      role: 'user',
      content: text || 'Create a component inspired by this image.',
    };
    const beforeJson = currentJson();
    const imgForUi = pendingImage ? pendingImage.dataUrl : null;
    if (pendingImage) {
      msg.imageBase64 = pendingImage.base64;
      msg.imageMime = pendingImage.mime;
    }

    history.push(msg);
    appendMessage('user', msg.content, { imageDataUrl: imgForUi });
    promptEl.value = '';
    clearPendingImage();

    busy = true;
    sendBtn.disabled = true;
    statusEl.textContent = 'Thinking…';
    statusEl.className = 'muted help';

    try {
      const appBase = location.pathname.replace(/\/components\/.*$/, '') || '/admin';
      const res = await fetch(`${appBase}/components/${encodeURIComponent(id)}/ai/chat`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ currentJson: beforeJson, messages: history }),
      });
      const data = await res.json();
      if (!res.ok || data.error) {
        history.pop();
        statusEl.textContent = data.error || `Request failed (HTTP ${res.status})`;
        statusEl.className = 'error help';
        return;
      }
      history.push({ role: 'assistant', content: data.reply });
      const problems = Array.isArray(data.problems) ? data.problems : [];
      const json = typeof data.json === 'string' ? data.json : null;
      let undoJson = null;
      let appliedJson = null;
      let applyError = '';
      if (json && problems.length === 0) {
        try {
          if (applyJsonToEditor(json)) {
            appliedJson = currentJson();
            if (!sameJson(beforeJson, appliedJson)) undoJson = beforeJson;
          } else {
            applyError = 'Could not apply the generated component to this editor.';
          }
        } catch (err) {
          applyError = `Could not apply the generated component: ${err.message}`;
        }
      }
      appendMessage('assistant', data.reply, { json, problems, undoJson, appliedJson });
      statusEl.textContent = applyError;
      statusEl.className = applyError ? 'error help' : 'muted help';
    } catch (err) {
      history.pop();
      statusEl.textContent = `Request failed: ${err.message}`;
      statusEl.className = 'error help';
    } finally {
      busy = false;
      sendBtn.disabled = false;
    }
  }

  sendBtn.addEventListener('click', send);
  if (clearBtn) {
    clearBtn.addEventListener('click', () => {
      history.length = 0;
      logEl.replaceChildren();
      statusEl.textContent = '';
    });
  }
})();
