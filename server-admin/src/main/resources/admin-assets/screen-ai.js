// AI-assisted screen creation. The server validates and saves the full draft before the editor reloads.
(function () {
  const root = document.getElementById('screen-ai-chat');
  if (!root) return;

  const id = root.dataset.id;
  const log = document.getElementById('screen-ai-messages');
  const prompt = document.getElementById('screen-ai-prompt');
  const sendButton = document.getElementById('screen-ai-send');
  const clearButton = document.getElementById('screen-ai-clear');
  const status = document.getElementById('screen-ai-status');
  const key = 'composecast.screen-ai.' + id;
  let history = [];
  let transcript = [];
  let busy = false;

  function saveState() {
    try {
      sessionStorage.setItem(key, JSON.stringify({ history, transcript }));
    } catch (_) {
      status.textContent = 'Chat state could not be kept for undo in this browser tab.';
      status.className = 'error help';
    }
  }

  function cleanReply(text) {
    return String(text || '').replace(/```(?:json)?\s*\n[\s\S]*?```/gi, '').trim();
  }

  function appendMessage(entry, index) {
    const item = document.createElement('div');
    item.className = 'ai-msg ai-msg-' + entry.role;
    const body = document.createElement('div');
    body.className = 'ai-msg-text';
    body.textContent = entry.role === 'assistant' ? (cleanReply(entry.content) || 'Screen draft updated.') : entry.content;
    item.appendChild(body);

    if (entry.problems && entry.problems.length) {
      const box = document.createElement('div');
      box.className = 'ai-msg-problems';
      const title = document.createElement('p');
      title.className = 'error';
      title.textContent = 'The generated screen did not pass validation:';
      box.appendChild(title);
      const list = document.createElement('ul');
      list.className = 'problems';
      entry.problems.forEach((problem) => {
        const li = document.createElement('li');
        const code = document.createElement('code');
        code.textContent = problem;
        li.appendChild(code);
        list.appendChild(li);
      });
      box.appendChild(list);
      const fix = document.createElement('button');
      fix.type = 'button';
      fix.className = 'chip';
      fix.textContent = 'Ask AI to fix';
      fix.addEventListener('click', () => {
        prompt.value = 'Fix these screen validation errors:\n- ' + entry.problems.join('\n- ');
        send();
      });
      box.appendChild(fix);
      item.appendChild(box);
    }

    const isLatest = index === transcript.length - 1;
    if (entry.role === 'assistant' && isLatest && entry.previousJson != null && !entry.undone) {
      const undo = document.createElement('button');
      undo.type = 'button';
      undo.className = 'chip ai-undo';
      undo.textContent = 'Undo latest AI change';
      undo.addEventListener('click', () => undoChange(entry, undo));
      item.appendChild(undo);
    }
    if (entry.role === 'assistant' && entry.undone) {
      const undone = document.createElement('span');
      undone.className = 'muted help';
      undone.textContent = 'Undone';
      item.appendChild(undone);
    }

    log.appendChild(item);
    log.scrollTop = log.scrollHeight;
  }

  function render() {
    transcript.forEach((entry, index) => appendMessage(entry, index));
  }

  try {
    const saved = JSON.parse(sessionStorage.getItem(key) || 'null');
    if (saved && Array.isArray(saved.history) && Array.isArray(saved.transcript)) {
      history = saved.history;
      transcript = saved.transcript;
    }
  } catch (_) {
    sessionStorage.removeItem(key);
  }
  render();

  async function undoChange(entry, button) {
    if (busy) return;
    busy = true;
    button.disabled = true;
    status.textContent = 'Restoring the previous screen…';
    status.className = 'muted help';
    try {
      const response = await fetch(root.dataset.undoUrl, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          expectedJson: entry.appliedJson,
          previousJson: entry.previousJson,
          previousWasDraft: entry.previousWasDraft,
        }),
      });
      const data = await response.json();
      if (!response.ok || data.error) {
        status.textContent = data.error || `Undo failed (HTTP ${response.status})`;
        status.className = 'error help';
        button.disabled = false;
        return;
      }
      const textarea = document.getElementById('json');
      if (textarea && typeof data.json === 'string') textarea.value = data.json;
      entry.undone = true;
      entry.previousJson = null;
      saveState();
      location.reload();
    } catch (error) {
      status.textContent = `Undo failed: ${error.message}`;
      status.className = 'error help';
      button.disabled = false;
    } finally {
      busy = false;
    }
  }

  async function send() {
    if (busy) return;
    const text = (prompt.value || '').trim();
    if (!text) return;
    if (window.composeCastVisualFlush && !(await window.composeCastVisualFlush(false))) {
      status.textContent = 'Save or fix the screen fields before asking AI.';
      status.className = 'error help';
      return;
    }
    const textarea = document.getElementById('json');
    if (!textarea) return;

    const userMessage = { role: 'user', content: text };
    log.querySelectorAll('button.ai-undo').forEach((button) => { button.disabled = true; });
    history.push(userMessage);
    transcript.push(userMessage);
    appendMessage(userMessage, transcript.length - 1);
    saveState();
    prompt.value = '';
    busy = true;
    sendButton.disabled = true;
    status.textContent = 'Designing and validating the screen…';
    status.className = 'muted help';

    try {
      const response = await fetch(root.dataset.chatUrl, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ expectedJson: textarea.value, messages: history }),
      });
      const data = await response.json();
      if (data.error || (!response.ok && !Array.isArray(data.problems))) {
        history.pop();
        status.textContent = data.error || `Request failed (HTTP ${response.status})`;
        status.className = 'error help';
        return;
      }

      const assistantMessage = { role: 'assistant', content: data.reply || '', problems: data.problems || [] };
      history.push({ role: 'assistant', content: assistantMessage.content });
      if (response.ok && data.json && assistantMessage.problems.length === 0) {
        assistantMessage.previousJson = data.previousJson;
        assistantMessage.appliedJson = data.json;
        assistantMessage.previousWasDraft = data.previousWasDraft === true;
        textarea.value = data.json;
      }
      transcript.push(assistantMessage);
      appendMessage(assistantMessage, transcript.length - 1);
      saveState();

      if (response.ok && data.json && assistantMessage.problems.length === 0) {
        status.textContent = 'Draft saved. Apps are unchanged until you publish.';
        status.className = 'ok help';
        location.reload();
      } else {
        status.textContent = assistantMessage.problems.length ? 'Nothing was saved; ask AI to fix the issues.' : '';
        status.className = assistantMessage.problems.length ? 'error help' : 'muted help';
      }
    } catch (error) {
      history.pop();
      status.textContent = `Request failed: ${error.message}`;
      status.className = 'error help';
    } finally {
      busy = false;
      sendButton.disabled = false;
    }
  }

  sendButton.addEventListener('click', send);
  prompt.addEventListener('keydown', (event) => {
    if (event.key === 'Enter' && !event.shiftKey && !event.isComposing) {
      event.preventDefault();
      send();
    }
  });
  clearButton.addEventListener('click', () => {
    history = [];
    transcript = [];
    log.replaceChildren();
    sessionStorage.removeItem(key);
    status.textContent = 'Chat cleared.';
    status.className = 'muted help';
  });
})();
