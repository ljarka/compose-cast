<#import "_layout.ftl" as layout>
<@layout.page title="Agents" user=user role=role>
<main class="wide">
  <div class="editor-head">
    <h1>Agents <@layout.uid "admin:agents.header"/></h1>
    <#if notice?has_content><span class="ok header-notice">${notice}</span></#if>
  </div>
  <p class="muted" style="margin-top:0">Server-wide AI, shared across all apps: MCP agent tokens (each token acts with at most your role on each app), the AI providers and the lessons the screen AI learnt.</p>

  <#if hasTokens!false>
  <section class="card" id="tokens">
    <h2 style="margin-top: 0">Agent tokens (MCP) <@layout.uid "admin:agents.tokens"/></h2>
    <p class="muted" style="margin-top: 0">Connect Claude Code or another MCP client to <code>${endpoint}</code> with a personal token.</p>

    <#if createdToken?has_content>
      <div class="card" style="background: var(--accent-bg); border-color: var(--accent); margin-bottom: 16px">
        <p style="margin-top: 0"><strong>Token "${createdName}" created.</strong> Copy it now — it will not be shown again.</p>
        <p style="margin: 8px 0"><code id="created-token" style="word-break: break-all">${createdToken}</code></p>
        <p class="muted" style="margin: 8px 0 4px">Claude Code command:</p>
        <pre style="margin: 0; padding: 10px; background: var(--bg); border: 1px solid var(--line); border-radius: 4px; overflow-x: auto"><code>${command}</code></pre>
      </div>
    </#if>

    <#if !canEdit>
      <p class="muted" style="margin-bottom: 0">Editors and admins can create agent tokens.</p>
    <#else>
      <#if tokens?size == 0>
        <p class="muted">No tokens yet.</p>
      <#else>
        <table style="margin-bottom: 16px">
          <thead><tr><th>Name</th><th>Prefix</th><th>Role</th><th>Created</th><th>Expires</th><th>Last used</th><th></th></tr></thead>
          <tbody>
            <#list tokens as t>
              <tr>
                <td>${t.name}</td>
                <td><code>${t.prefix}…</code></td>
                <td><span class="status status-unpublished">${t.role}</span></td>
                <td><time datetime="${t.createdAtIso}" title="${t.createdAtExact}">${t.createdAt}</time></td>
                <td><#if t.expiresAt?has_content><time datetime="${t.expiresAtIso}" title="${t.expiresAtExact}">${t.expiresAt}</time><#else>never</#if></td>
                <td><#if t.lastUsedAt?has_content><time datetime="${t.lastUsedAtIso}" title="${t.lastUsedAtExact}">${t.lastUsedAt}</time><#else>never</#if></td>
                <td style="text-align:right">
                  <form method="post" action="/admin/agents/tokens/${t.id}/revoke" style="margin: 0">
                    <button type="submit" class="chip" aria-label="Revoke ${t.name}" style="margin: 0">Revoke</button>
                  </form>
                </td>
              </tr>
            </#list>
          </tbody>
        </table>
      </#if>

      <#if tokenError?has_content><p class="error">${tokenError}</p></#if>
      <form method="post" action="/admin/agents/tokens">
        <div class="row">
          <div>
            <label for="token-name">Token name</label>
            <input id="token-name" name="name" value="${newTokenName}" placeholder="Claude Code" maxlength="64" required>
          </div>
          <div>
            <label for="token-role">Role</label>
            <select id="token-role" name="role" style="width:100%;padding:8px 10px;font:14px var(--mono);background:var(--bg);color:inherit;border:1px solid var(--line-strong);border-radius:4px">
              <#list roles as r><option value="${r}"<#if r == defaultRole> selected</#if>>${r}</option></#list>
            </select>
          </div>
          <div>
            <label for="token-validity">Validity</label>
            <select id="token-validity" name="validity" style="width:100%;padding:8px 10px;font:14px var(--mono);background:var(--bg);color:inherit;border:1px solid var(--line-strong);border-radius:4px">
              <#list validities as v><option value="${v}">${v}</option></#list>
            </select>
          </div>
          <div style="flex: 0 0 auto"><button type="submit">Create token</button></div>
        </div>
      </form>
    </#if>
  </section>
  </#if>

  <form class="card" id="ai" method="post" action="/admin/agents/ai" style="margin-top: 24px">
    <h2 style="margin-top: 0">AI Assistant <@layout.uid "admin:agents.ai"/></h2>
    <p class="muted" style="margin-top: 0">Used by the visual editor's screen AI, the component designer and the Preview app's authoring chat.
      <#if !(isAdmin!false)> Only server admins can change the AI providers.</#if></p>
    <#if aiProblems?size != 0>
      <ul class="problems error"><#list aiProblems as p><li>${p}</li></#list></ul>
    </#if>
    <div class="row">
      <div>
        <label for="aiProvider">Provider</label>
        <select id="aiProvider" name="aiProvider"<#if !(isAdmin!false)> disabled</#if> style="width:100%;padding:8px 10px;font:14px var(--mono);background:var(--bg);color:inherit;border:1px solid var(--line-strong);border-radius:4px">
          <option value=""<#if aiProvider == ""> selected</#if>>Off</option>
          <option value="ollama"<#if aiProvider == "ollama"> selected</#if>>Ollama</option>
          <option value="openai"<#if aiProvider == "openai"> selected</#if>>OpenAI-compatible</option>
        </select>
      </div>
      <div>
        <label for="aiBaseUrl">Base URL</label>
        <input id="aiBaseUrl" name="aiBaseUrl" value="${aiBaseUrl}" placeholder="http://localhost:11434"<#if !(isAdmin!false)> readonly</#if>>
      </div>
      <div>
        <label for="aiModel">Model</label>
        <input id="aiModel" name="aiModel" value="${aiModel}" placeholder="gpt-4o"<#if !(isAdmin!false)> readonly</#if>>
      </div>
    </div>
    <#if isAdmin!false>
      <div class="row">
        <div>
          <label for="aiApiKey">API key<#if hasAiApiKey> (saved — leave blank to keep)</#if></label>
          <input id="aiApiKey" name="aiApiKey" type="password" autocomplete="off">
        </div>
        <#if hasAiApiKey>
          <div style="flex:0 0 auto"><label class="toggle"><input type="checkbox" name="clearAiApiKey" value="on" style="width:auto"> Clear key</label></div>
        </#if>
      </div>
    </#if>

    <h2 style="margin-top: 24px">AI Image Generation <@layout.uid "admin:agents.ai-image"/></h2>
    <div class="row">
      <div>
        <label for="aiImageProvider">Provider</label>
        <select id="aiImageProvider" name="aiImageProvider"<#if !(isAdmin!false)> disabled</#if> style="width:100%;padding:8px 10px;font:14px var(--mono);background:var(--bg);color:inherit;border:1px solid var(--line-strong);border-radius:4px">
          <option value=""<#if aiImageProvider == ""> selected</#if>>Off</option>
          <option value="openai"<#if aiImageProvider == "openai"> selected</#if>>OpenAI-compatible</option>
        </select>
      </div>
      <div>
        <label for="aiImageBaseUrl">Base URL</label>
        <input id="aiImageBaseUrl" name="aiImageBaseUrl" value="${aiImageBaseUrl}" placeholder="https://api.openai.com/v1"<#if !(isAdmin!false)> readonly</#if>>
      </div>
      <div>
        <label for="aiImageModel">Model</label>
        <input id="aiImageModel" name="aiImageModel" value="${aiImageModel}" placeholder="gpt-image-1"<#if !(isAdmin!false)> readonly</#if>>
      </div>
    </div>
    <#if isAdmin!false>
      <div class="row">
        <div>
          <label for="aiImageApiKey">API key<#if hasAiImageApiKey> (saved — leave blank to keep)</#if></label>
          <input id="aiImageApiKey" name="aiImageApiKey" type="password" autocomplete="off">
        </div>
        <#if hasAiImageApiKey>
          <div style="flex:0 0 auto"><label class="toggle"><input type="checkbox" name="clearAiImageApiKey" value="on" style="width:auto"> Clear key</label></div>
        </#if>
      </div>
      <button type="submit">Save AI settings</button>
    </#if>
  </form>

  <#if hasLessons!false>
  <section class="card" id="lessons" style="margin-top: 24px">
    <h2 style="margin-top: 0">AI lessons <@layout.uid "admin:agents.lessons"/></h2>
    <p class="muted" style="margin-top: 0">Rules the screen AI learnt from its own fixed mistakes, shared across every app (up to ${maxLessons} approved).</p>
    <#if lessons?size == 0>
      <p class="muted" style="margin-bottom: 0">No lessons yet.</p>
    <#else>
      <table>
        <thead><tr><th>Rule</th><th>Signature</th><th>Status</th><th>Stats</th><#if canManageLessons!false><th></th></#if></tr></thead>
        <tbody>
          <#list lessons as l>
            <tr data-lesson="${l.signature}">
              <td>
                <div>${l.text}</div>
                <#if l.protocolSuggestion?has_content><div class="muted" style="font-size:12px">Protocol idea: ${l.protocolSuggestion}</div></#if>
              </td>
              <td><code>${l.signature}</code></td>
              <td><span class="status <#if l.approved>status-published<#else>status-draft</#if>"><#if l.approved>approved<#else>pending</#if></span></td>
              <td class="muted" style="font-size:12px;white-space:nowrap">${l.occurrences}× seen · ${l.uses}× used · ${l.repeats}× repeated</td>
              <#if canManageLessons!false>
                <td style="white-space:nowrap">
                  <#if !l.approved><form method="post" action="/admin/agents/lessons/${l.id?c}/approve" style="display:inline;margin:0"><button type="submit" style="margin:0;padding:4px 10px">Approve</button></form></#if>
                  <form method="post" action="/admin/agents/lessons/${l.id?c}/delete" style="display:inline;margin:0"><button type="submit" class="chip" style="margin:0">Delete</button></form>
                </td>
              </#if>
            </tr>
          </#list>
        </tbody>
      </table>
    </#if>
  </section>
  </#if>
  <#if hasTraces!false>
  <section class="card" id="traces" style="margin-top: 24px">
    <div class="row" style="justify-content:space-between;align-items:center;margin-bottom:8px">
      <h2 style="margin: 0">AI traces <@layout.uid "admin:agents.traces"/></h2>
      <#if canManageLessons!false>
        <form method="post" action="/admin/agents/probe" style="margin: 0; flex: 0 0 auto">
          <button type="submit" id="test-provider-btn" style="margin: 0; padding: 6px 12px"<#if !(hasAi!false)> disabled title="Configure an AI provider above first"</#if>>Test provider</button>
        </form>
      </#if>
    </div>
    <p class="muted" style="margin-top: 0">Diagnostic metadata from recent AI chat turns and provider probes (last ${maxTraces}, newest first; message bodies are never stored).</p>
    <#if probeNotice?has_content>
      <p class="<#if probeOk!false>ok<#else>error</#if>" id="probe-notice">${probeNotice}</p>
    </#if>
    <#if traces?size == 0>
      <p class="muted" style="margin-bottom: 0">No AI traces yet.</p>
    <#else>
      <table>
        <thead><tr><th>Status</th><th>App</th><th>Screen</th><th>Model</th><th>Latency</th><th>Detail</th><th>Time</th></tr></thead>
        <tbody>
          <#list traces as tr>
            <tr data-trace-status="${tr.status}" data-trace-screen="${tr.screenId}">
              <td><span class="status ${tr.statusClass}">${tr.status}</span></td>
              <td><#if tr.appId?has_content><code>${tr.appId}</code><#else><span class="muted">—</span></#if></td>
              <td><code>${tr.screenId}</code></td>
              <td>
                <div><code>${tr.model}</code></div>
                <div class="muted" style="font-size:12px">${tr.provider} · ${tr.messagesCount} msg · ${tr.requestBytes} B</div>
              </td>
              <td style="white-space:nowrap">${tr.latencyMs} ms</td>
              <td><#if tr.detail?has_content><code>${tr.detail}</code><#else><span class="muted">—</span></#if></td>
              <td style="white-space:nowrap"><time datetime="${tr.createdAtIso}" title="${tr.createdAtExact}">${tr.createdAt}</time></td>
            </tr>
          </#list>
        </tbody>
      </table>
    </#if>
  </section>
  </#if>
</main>
</@layout.page>
