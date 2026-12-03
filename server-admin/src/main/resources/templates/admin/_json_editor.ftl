<#-- JSON code editor (ADR 0037): CodeMirror 5 from the CDN with integrity hashes, enhancing every
     <textarea data-code="json">. The textarea stays the source of truth for forms, HTMX and scripts:
     its `value` property reads/writes the editor, edits are mirrored into it and fire `input`.
     Without the CDN the plain textarea keeps working. -->
<#assign cm = "https://unpkg.com/codemirror@5.65.21/">
<link rel="stylesheet" href="${cm}lib/codemirror.css" integrity="sha384-bsaAhvdduZPAwUb7RRLRvDgtEtOsggrgjkr/EjPO1i/vdoi+DmdLaG79UOt6M5hD" crossorigin="anonymous">
<link rel="stylesheet" href="${cm}addon/fold/foldgutter.css" integrity="sha384-gW0T7WIPsj+5+b/qOsKxiwxdUCfZsjfGtzACaGGLdwEHq/pZ4aS5daCrQznA4Y8H" crossorigin="anonymous">
<link rel="stylesheet" href="${cm}addon/dialog/dialog.css" integrity="sha384-md19vSE9P4AgqWc2VTrqi+l5aPSvW1m6Fojz+kEpMvFCgZfSY7TB8vcUp6o6ncKU" crossorigin="anonymous">
<script src="${cm}lib/codemirror.js" integrity="sha384-YbR2n4zUtdAz2YuqQsJFpjrgTl5SPEm0NG+y8/y3R63tAWTA3O7TOyIWyYYcqUqU" crossorigin="anonymous"></script>
<script src="${cm}mode/javascript/javascript.js" integrity="sha384-UEBcG5Bts/NmkO8UcF+Jq5qLb7Z1SVsz66bvds73oF8/I6p33YGu3l9bgAs27nNj" crossorigin="anonymous"></script>
<script src="${cm}addon/edit/matchbrackets.js" integrity="sha384-BR0XTjTC3KMLHwZITuYVfySwKtsCtaKjnWj5Rk0rSQRWxnq1kO82+K8EKFmw/sW5" crossorigin="anonymous"></script>
<script src="${cm}addon/edit/closebrackets.js" integrity="sha384-pF/JiVjqZ1pMXmw6/3YCvu7PgYNcVJTxusZ7AuvTvSFR9iw74b85dWF5WYXeQ5t5" crossorigin="anonymous"></script>
<script src="${cm}addon/fold/foldcode.js" integrity="sha384-CuXFmAVUOt4I7Pd2lbA7N/01JQ8nPHBjG3RD8XQEA7GliZKXWgHCKoGdgdYV23JU" crossorigin="anonymous"></script>
<script src="${cm}addon/fold/foldgutter.js" integrity="sha384-RGh7YF44e45iAIqueURleEQC7RHvpzMUdpU+fqiIsbOOJdgupIf+287BbM1za4vJ" crossorigin="anonymous"></script>
<script src="${cm}addon/fold/brace-fold.js" integrity="sha384-Gk9oy57aJ1GhL9olRThY4/vt43s3ITCd6Z8IW0fG1YMs41LbcmCQOmmvIhk17m7p" crossorigin="anonymous"></script>
<script src="${cm}addon/dialog/dialog.js" integrity="sha384-FV8vL89nnU1VWPuHBUuUYCYWH8ozli0A7PAY8C7CJd4oRDnQZ80UNPQjXcRp6mfq" crossorigin="anonymous"></script>
<script src="${cm}addon/search/searchcursor.js" integrity="sha384-Fb0JQymUnTS6/ObRqQC2jFewjRP/5GdhVYdNSrgR5LhWLaTDi2OPvCRqoJlRGrDm" crossorigin="anonymous"></script>
<script src="${cm}addon/search/search.js" integrity="sha384-YOqVmw4q7LIontAg+aAO3ue2A9YlY53lFxQyY4JnsmE1/Wdv4NEvyMa04z7nffwb" crossorigin="anonymous"></script>
<script src="${cm}addon/search/jump-to-line.js" integrity="sha384-qU9pfFaYcEkul+GsCYBPyiV4+N4xbAzYE/AjabTWGi44x+I3pC7J9SvmTMElGRMD" crossorigin="anonymous"></script>
<script src="${cm}addon/selection/active-line.js" integrity="sha384-QhD10EHRrst6CIOzeEBXQhUT95YVJN1EV8uX2Jb5S3+qw/ozbvUE5Zn5uILnZg96" crossorigin="anonymous"></script>
<style>
  :root { --cm-key: #1c5fb8; --cm-str: #2b8a3e; --cm-num: #c2255c; --cm-atom: #862e9c; --cm-match: rgba(59,91,219,.22);
          --cm-active: rgba(59,91,219,.06); --cm-sel: rgba(59,91,219,.20); }
  :root[data-theme="dark"] { --cm-key: #8fb8ff; --cm-str: #8ce99a; --cm-num: #ffa8c5; --cm-atom: #e599f7;
          --cm-match: rgba(116,143,252,.35); --cm-active: rgba(255,255,255,.05); --cm-sel: rgba(116,143,252,.35); }
  @media (prefers-color-scheme: dark) {
    :root:not([data-theme="light"]) { --cm-key: #8fb8ff; --cm-str: #8ce99a; --cm-num: #ffa8c5; --cm-atom: #e599f7;
          --cm-match: rgba(116,143,252,.35); --cm-active: rgba(255,255,255,.05); --cm-sel: rgba(116,143,252,.35); }
  }
  .code-tools { display: flex; flex-wrap: wrap; align-items: center; gap: 6px; margin: 4px 0 6px; }
  .code-tools button { margin: 0; padding: 3px 10px; font-size: 13px; color: var(--fg); background: var(--bg);
                       border: 1px solid var(--line); }
  .code-tools button:hover { border-color: var(--accent); }
  .code-tools .code-msg { font-size: 13px; }
  .code-path { display: flex; flex-wrap: wrap; align-items: center; gap: 2px; min-height: 26px; margin: 0 0 6px;
               font: 12px ui-monospace, SFMono-Regular, Menlo, monospace; }
  .code-path button { margin: 0; padding: 1px 6px; font: inherit; color: var(--accent); background: transparent;
                      border: 1px solid transparent; border-radius: 4px; }
  .code-path button:hover { border-color: var(--line); }
  .code-path .sep { color: var(--muted); }
  .code-path a { margin-left: 8px; color: var(--accent); }
  .cm-json .CodeMirror { height: 60vh; min-height: 240px; font: 13px/1.5 ui-monospace, SFMono-Regular, Menlo, monospace;
                         color: var(--fg); background: var(--bg); border: 1px solid var(--line); border-radius: 6px; }
  .cm-json .CodeMirror-gutters { background: var(--card); border-right: 1px solid var(--line); }
  .cm-json .CodeMirror-linenumber { color: var(--muted); }
  .cm-json .CodeMirror-cursor { border-left-color: var(--fg); }
  .cm-json .CodeMirror-activeline-background { background: var(--cm-active); }
  .cm-json .CodeMirror-selected, .cm-json .CodeMirror-focused .CodeMirror-selected { background: var(--cm-sel); }
  .cm-json .cm-string { color: var(--cm-str); }
  .cm-json .cm-string.cm-property, .cm-json .cm-property { color: var(--cm-key); }
  .cm-json .cm-number { color: var(--cm-num); }
  .cm-json .cm-atom { color: var(--cm-atom); }
  .cm-json .CodeMirror-matchingbracket { color: inherit !important; background: var(--cm-match); outline: 1px solid var(--accent); }
  .cm-json .CodeMirror-nonmatchingbracket { color: var(--error) !important; }
  .cm-json .CodeMirror-foldmarker { color: var(--accent); text-shadow: none; font-family: inherit; }
  .cm-json .CodeMirror-foldgutter-open, .cm-json .CodeMirror-foldgutter-folded { color: var(--muted); }
  .cm-json .CodeMirror-dialog { background: var(--card); color: var(--fg); }
  .cm-json .CodeMirror-dialog input { width: 20em; padding: 2px 4px; }
</style>
<script><#noparse>
(function () {
  "use strict";
  // Index a JSON text: every value's path, [from, to) offsets and, for objects, their "type".
  // Returns null when the text is not valid JSON (the problems list explains why).
  function indexJson(text) {
    var i = 0, spans = [];
    function ws() { while (i < text.length && " \t\n\r".indexOf(text[i]) >= 0) i++; }
    function fail() { throw new Error("json"); }
    function str() {
      if (text[i] !== '"') fail();
      var from = i++;
      while (i < text.length && text[i] !== '"') i += text[i] === "\\" ? 2 : 1;
      if (i >= text.length) fail();
      i++;
      return JSON.parse(text.slice(from, i));
    }
    function value(path) {
      ws();
      var from = i, c = text[i], type = null;
      if (c === "{") {
        i++; ws();
        if (text[i] === "}") i++;
        else for (;;) {
          ws(); var key = str(); ws();
          if (text[i++] !== ":") fail();
          var v = value(path.concat(key));
          if (key === "type" && typeof v === "string") type = v;
          ws();
          if (text[i] === ",") { i++; continue; }
          if (text[i++] !== "}") fail();
          break;
        }
        spans.push({ path: path, from: from, to: i, kind: "object", type: type });
        return undefined;
      }
      if (c === "[") {
        i++; ws();
        if (text[i] === "]") i++;
        else for (var n = 0; ; n++) {
          value(path.concat(String(n))); ws();
          if (text[i] === ",") { i++; continue; }
          if (text[i++] !== "]") fail();
          break;
        }
        spans.push({ path: path, from: from, to: i, kind: "array" });
        return undefined;
      }
      if (c === '"') { var s = str(); spans.push({ path: path, from: from, to: i, kind: "value" }); return s; }
      var m = /^(?:-?\d+(?:\.\d+)?(?:[eE][+-]?\d+)?|true|false|null)/.exec(text.slice(i, i + 64));
      if (!m) fail();
      i += m[0].length;
      spans.push({ path: path, from: from, to: i, kind: "value" });
      return undefined;
    }
    try {
      value([]); ws();
      if (i !== text.length) return null;
      return spans;
    } catch (e) { return null; }
  }

  // The containers (objects, arrays) around an offset, outermost first.
  function chainAt(spans, offset) {
    return spans.filter(function (s) { return s.kind !== "value" && s.from <= offset && offset < s.to; })
      .sort(function (a, b) { return a.from - b.from || b.to - a.to; });
  }

  function enhance(ta) {
    if (ta.dataset.codeReady || !window.CodeMirror) return;
    ta.dataset.codeReady = "1";
    var native = Object.getOwnPropertyDescriptor(HTMLTextAreaElement.prototype, "value");
    var readOnly = ta.hasAttribute("readonly");
    var wrap = document.createElement("div");
    wrap.className = "cm-json";
    ta.parentNode.insertBefore(wrap, ta);

    var tools = document.createElement("div");
    tools.className = "code-tools";
    tools.innerHTML =
      (readOnly ? "" : '<button type="button" data-code-act="format" title="Indent the JSON with 2 spaces (Shift+Alt+F)">Format</button>') +
      '<button type="button" data-code-act="fold" title="Collapse every block">Collapse all</button>' +
      '<button type="button" data-code-act="unfold" title="Expand every block">Expand all</button>' +
      '<button type="button" data-code-act="select" title="Select the enclosing block; again: its parent (Shift+Alt+→)">Select block</button>' +
      '<button type="button" data-code-act="copy" title="Copy the selection, or the block around the cursor">Copy block</button>' +
      '<span class="muted code-msg" aria-live="polite">Ctrl/⌘+F find · Alt+G go to line · click ▾ in the gutter to fold</span>';
    var path = document.createElement("div");
    path.className = "code-path";
    path.setAttribute("aria-label", "Position in the JSON");
    wrap.appendChild(tools);
    wrap.appendChild(path);
    var msg = tools.querySelector(".code-msg");
    var defaultMsg = msg.textContent;
    function say(text, isError) {
      msg.textContent = text;
      msg.className = (isError ? "error" : "muted") + " code-msg";
      clearTimeout(say.t);
      say.t = setTimeout(function () { msg.textContent = defaultMsg; msg.className = "muted code-msg"; }, 4000);
    }

    var cm = CodeMirror(wrap, {
      value: native.get.call(ta),
      mode: { name: "javascript", json: true },
      readOnly: readOnly,
      lineNumbers: true,
      matchBrackets: true,
      autoCloseBrackets: !readOnly,
      gutters: ["CodeMirror-linenumbers", "CodeMirror-foldgutter"],
      // A folded block says what it holds: { row … }, [ 3 items ].
      foldOptions: { widget: function (from) { return foldLabel(from); } },
      styleActiveLine: true,
      tabSize: 2,
      indentUnit: 2,
      extraKeys: {
        "Tab": function (c) { c.somethingSelected() ? c.indentSelection("add") : c.replaceSelection("  "); },
        "Shift-Tab": function (c) { c.indentSelection("subtract"); },
        "Shift-Alt-F": function () { format(); },
        "Shift-Alt-Right": function () { selectBlock(); },
        "Alt-G": "jumpToLine",
      },
    });
    ta.style.display = "none";
    // foldgutter.js draws its markers when the option is set: set in the constructor, the gutter
    // stays empty until the first scroll or edit (seen in Chromium, CodeMirror 5.65.21).
    cm.setOption("foldGutter", true);

    var cache = { gen: -1, spans: null };
    function spans() {
      var gen = cm.changeGeneration();
      if (cache.gen !== gen) cache = { gen: gen, spans: indexJson(cm.getValue()) };
      return cache.spans;
    }
    function foldLabel(from) {
      var all = spans(), at = cm.indexFromPos(from) - 1;
      var s = all && all.filter(function (x) { return x.kind !== "value" && x.from === at; })[0];
      if (!s) return "\u2194";
      if (s.kind === "object") return s.type ? " " + s.type + " \u2026 " : "\u2026";
      var n = all.filter(function (x) { return x.path.length === s.path.length + 1 && x.from > s.from && x.to < s.to; }).length;
      return " " + n + (n === 1 ? " item " : " items ");
    }
    function range(s) { return [cm.posFromIndex(s.from), cm.posFromIndex(s.to)]; }

    // Keep the textarea (forms, HTMX `hx-include`, other scripts) in step with the editor.
    var external = false;
    Object.defineProperty(ta, "value", {
      configurable: true,
      get: function () { return cm.getValue(); },
      set: function (v) {
        v = v == null ? "" : String(v);
        native.set.call(ta, v);
        if (v !== cm.getValue()) { external = true; cm.setValue(v); external = false; }
      },
    });
    cm.on("change", function () {
      native.set.call(ta, cm.getValue());
      if (!external) ta.dispatchEvent(new Event("input", { bubbles: true }));
    });
    if (ta.form) ta.form.addEventListener("formdata", function (e) { if (ta.name) e.formData.set(ta.name, cm.getValue()); });
    // Drawn while hidden (e.g. another tab was open)? Redraw once it has a size.
    if (window.ResizeObserver) new ResizeObserver(function () { cm.refresh(); placeStart(); }).observe(wrap);

    function format() {
      if (readOnly) return;
      try {
        var text = JSON.stringify(JSON.parse(cm.getValue()), null, 2);
        if (text !== cm.getValue()) {
          var cur = cm.getCursor();
          cm.setValue(text);
          cm.setCursor(Math.min(cur.line, cm.lastLine()), 0);
        }
        say("Formatted");
      } catch (e) {
        say("Cannot format: " + e.message, true);
      }
      cm.focus();
    }

    // The innermost block around the selection; when the selection already is that block, its parent.
    function blockFor(from, to) {
      var all = spans();
      if (!all) return null;
      var a = cm.indexFromPos(from), b = cm.indexFromPos(to);
      var around = all.filter(function (s) { return s.kind !== "value" && s.from <= a && b <= s.to && !(s.from === a && s.to === b); })
        .sort(function (x, y) { return (x.to - x.from) - (y.to - y.from); });
      return around[0] || null;
    }
    function selectBlock() {
      var s = blockFor(cm.getCursor("from"), cm.getCursor("to"));
      if (!s) { say(spans() ? "No enclosing block" : "Not valid JSON: fix it first", !spans()); return; }
      var r = range(s);
      cm.setSelection(r[0], r[1]);
      cm.scrollIntoView({ from: r[0], to: r[1] }, 40);
      cm.focus();
    }
    function copyBlock() {
      if (!cm.somethingSelected()) {
        var s = blockFor(cm.getCursor(), cm.getCursor());
        if (!s) { say(spans() ? "Nothing to copy" : "Not valid JSON: select the text yourself", true); return; }
        var r = range(s);
        cm.setSelection(r[0], r[1]);
      }
      var text = cm.getSelection();
      var done = function () { say("Copied " + text.split("\n").length + " lines"); };
      if (navigator.clipboard && window.isSecureContext) {
        navigator.clipboard.writeText(text).then(done, function () { say("Selected — press Ctrl/⌘+C", false); });
      } else {
        say("Selected — press Ctrl/⌘+C", false);
      }
      cm.focus();
    }

    tools.addEventListener("click", function (e) {
      var b = e.target.closest("[data-code-act]");
      if (!b) return;
      var act = b.dataset.codeAct;
      if (act === "format") format();
      else if (act === "fold") cm.operation(function () { for (var l = cm.lastLine(); l > cm.firstLine(); l--) cm.foldCode(CodeMirror.Pos(l, 0), null, "fold"); });
      else if (act === "unfold") cm.execCommand("unfoldAll");
      else if (act === "select") selectBlock();
      else if (act === "copy") copyBlock();
    });

    // Breadcrumb: where the cursor is (components › 2 › children › 0 (row)); a click selects that block.
    function label(s) {
      var key = s.path.length ? s.path[s.path.length - 1] : "screen";
      return s.type ? key + " (" + s.type + ")" : key;
    }
    function renderPath() {
      var all = spans();
      path.textContent = "";
      if (!all) { path.innerHTML = '<span class="muted">Not valid JSON — the problems below say where.</span>'; return; }
      var chain = chainAt(all, cm.indexFromPos(cm.getCursor()));
      chain.forEach(function (s, n) {
        if (n) { var sep = document.createElement("span"); sep.className = "sep"; sep.textContent = "›"; path.appendChild(sep); }
        var b = document.createElement("button");
        b.type = "button";
        b.textContent = label(s);
        b.title = "Select " + (s.path.join(".") || "the whole JSON") + " (lines " + (cm.posFromIndex(s.from).line + 1) + "–" + (cm.posFromIndex(s.to).line + 1) + ")";
        b.addEventListener("click", function () { var r = range(s); cm.setSelection(r[0], r[1]); cm.focus(); });
        path.appendChild(b);
      });
      var link = ta.dataset.treeLink;
      for (var k = chain.length - 1; link && k > 0; k--) {
        var row = document.querySelector('.tree-row[data-node="' + CSS.escape(chain[k].path.join(".")) + '"] > a');
        if (row) {
          var a = document.createElement("a");
          a.href = row.getAttribute("href");
          a.textContent = "Open " + label(chain[k]) + " in the tree";
          path.appendChild(a);
          break;
        }
      }
    }
    var pending = null;
    cm.on("cursorActivity", function () { clearTimeout(pending); pending = setTimeout(renderPath, 120); });

    // Start at the node selected elsewhere (the visual editor's tree). Only the editor scrolls: CodeMirror's
    // own setCursor/scrollIntoView also scroll the window, which jumped the page to the code on every
    // tree click. Done once the editor has a size (it may sit in a collapsed card).
    var start = ta.dataset.codeSelect;
    var found = start && (spans() || []).filter(function (s) { return s.path.join(".") === start; })[0];
    var startPos = found ? range(found)[0] : null;
    function placeStart() {
      if (!startPos || !wrap.offsetHeight) return;
      cm.setCursor(startPos, null, { scroll: false });
      cm.scrollTo(null, Math.max(0, cm.charCoords(startPos, "local").top - 80));
      startPos = null;
    }
    placeStart();
    renderPath();
    ta.composeCastEditor = cm;
  }

  function enhanceAll(root) { (root || document).querySelectorAll('textarea[data-code="json"]').forEach(enhance); }
  if (document.readyState === "loading") document.addEventListener("DOMContentLoaded", function () { enhanceAll(); });
  else enhanceAll();
  window.composeCastJsonEditor = { enhanceAll: enhanceAll, indexJson: indexJson };
})();
</#noparse></script>
