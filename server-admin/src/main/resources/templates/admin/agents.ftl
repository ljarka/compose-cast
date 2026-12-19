<#import "_layout.ftl" as layout>
<@layout.page title=title user=user role=role>
<main class="wide">
  <h1>Agents<@layout.uid "admin:agents.header"/></h1>
  <p class="muted">AI on this server: the assistant that writes screens and components, image generation, the lessons the screen AI learnt, and tokens for your own AI agents (MCP).</p>
  <#if notice?has_content><p class="ok" role="status">${notice}</p></#if>

  <form class="card" id="ai" method="post" action="/admin/agents/ai">
    <#if aiProblems?has_content>
      <p class="error" role="alert">Not saved:</p>
      <ul class="problems"><#list aiProblems as p><li><code>${p}</code></li></#list></ul>
    </#if>
    <#if !isAdmin><p class="muted">Only admins can change the AI providers.</p></#if>
    <h2 style="margin-top: 0">AI Assistant<@layout.uid "admin:agents.ai"/></h2>
    <div class="row">
      <div style="flex: 0 1 200px">
        <label for="aiProvider">Provider</label>
        <select id="aiProvider" name="aiProvider" style="width: 100%"<#if !isAdmin> disabled</#if>>
          <option value=""<#if aiProvider == ""> selected</#if>>Disabled</option>
          <option value="ollama"<#if aiProvider == "ollama"> selected</#if>>Ollama</option>
          <option value="openai"<#if aiProvider == "openai"> selected</#if>>OpenAI-compatible</option>
        </select>
      </div>
      <div>
        <label for="aiBaseUrl">API Base URL</label>
        <input id="aiBaseUrl" name="aiBaseUrl" value="${aiBaseUrl}" placeholder="http://host.docker.internal:11434 or https://api.openai.com/v1"<#if !isAdmin> readonly</#if>>
      </div>
      <div>
        <label for="aiModel">Model</label>
        <input id="aiModel" name="aiModel" value="${aiModel}" placeholder="gemma3, llama3.2-vision, gpt-4o"<#if !isAdmin> readonly</#if>>
      </div>
    </div>
    <div class="row">
      <div>
        <label for="aiApiKey">API key <span class="muted">(optional for Ollama)</span></label>
        <input id="aiApiKey" name="aiApiKey" type="password" value="" autocomplete="new-password" placeholder="<#if hasAiApiKey>•••••••• (saved — leave empty to keep)<#else>sk-… (leave empty if not needed)</#if>"<#if !isAdmin> readonly</#if>>
      </div>
    </div>
    <#if isAdmin && hasAiApiKey><label class="toggle"><input type="checkbox" name="clearAiApiKey"> Clear saved API key</label></#if>
    <p class="muted">Enables the AI chat on custom component and screen pages and in the Preview app (with an optional inspiration image for vision-capable models). When running in Docker, use <code>http://host.docker.internal:11434</code> to reach Ollama on the host.</p>

    <h2>AI Image Generation<@layout.uid "admin:agents.ai-image"/></h2>
    <div class="row">
      <div style="flex: 0 1 200px">
        <label for="aiImageProvider">Provider</label>
        <select id="aiImageProvider" name="aiImageProvider" style="width: 100%"<#if !isAdmin> disabled</#if>>
          <option value=""<#if aiImageProvider == ""> selected</#if>>Disabled</option>
          <option value="openai"<#if aiImageProvider == "openai"> selected</#if>>OpenAI-compatible</option>
        </select>
      </div>
      <div>
        <label for="aiImageBaseUrl">API Base URL</label>
        <input id="aiImageBaseUrl" name="aiImageBaseUrl" value="${aiImageBaseUrl}" placeholder="https://openrouter.ai/api/v1 or https://api.openai.com/v1"<#if !isAdmin> readonly</#if>>
      </div>
      <div>
        <label for="aiImageModel">Image model</label>
        <input id="aiImageModel" name="aiImageModel" value="${aiImageModel}" placeholder="google/gemini-2.5-flash-image-preview, gpt-image-1"<#if !isAdmin> readonly</#if>>
      </div>
    </div>
    <div class="row">
      <div>
        <label for="aiImageApiKey">API key</label>
        <input id="aiImageApiKey" name="aiImageApiKey" type="password" value="" autocomplete="new-password" placeholder="<#if hasAiImageApiKey>•••••••• (saved — leave empty to keep)<#else>sk-… (leave empty if not needed)</#if>"<#if !isAdmin> readonly</#if>>
      </div>
    </div>
    <#if isAdmin && hasAiImageApiKey><label class="toggle"><input type="checkbox" name="clearAiImageApiKey"> Clear saved image API key</label></#if>
    <p class="muted">Enables AI image generation on Image/Icon components in the visual editor and lets the screen AI generate bespoke images stored on this server.</p>
    <#if isAdmin><button type="submit">Save AI settings</button></#if>
  </form>

  <#if hasLessons>
  <section class="card" id="lessons" style="margin-top: 20px">
    <h2 style="margin-top: 0">AI lessons<@layout.uid "admin:agents.lessons"/></h2>
    <p class="muted">Rules the screen AI wrote after fixing its own mistakes. Approved lessons (at most ${maxLessons}) go into every screen prompt and into what agents get from <code>get_format</code>; approving one more replaces the least used. “Used” counts turns that concerned the lesson's component, “repeated” the ones where the error came back anyway.</p>
    <#if lessons?has_content>
    <table>
      <thead><tr><th>Lesson</th><th>Status</th><th>Effect</th><#if canEdit><th>Actions</th></#if></tr></thead>
      <tbody>
      <#list lessons as l>
        <tr data-lesson="${l.signature}">
          <td>
            ${l.text}
            <div class="muted"><code>${l.signature}</code> · from <code>${l.screenId}</code> · seen ${l.occurrences}×</div>
            <#if l.protocolSuggestion?has_content><div class="muted">Suggested protocol change: ${l.protocolSuggestion}</div></#if>
            <details><summary class="muted">Original error</summary><code>${l.problem}</code></details>
          </td>
          <td><span class="status">${l.approved?then("approved", "waiting for approval")}</span></td>
          <td class="muted"><#if l.approved>used ${l.uses}× · helped ${l.helped} · repeated ${l.repeats}<#if l.lastUsedAt?has_content><br>last ${l.lastUsedAt}</#if><#else>–</#if></td>
          <#if canEdit>
          <td>
            <div class="toolbar" style="margin: 0">
              <#if !l.approved><form method="post" action="/admin/agents/lessons/${l.id?c}/approve" style="margin: 0"><button type="submit">Approve</button></form></#if>
              <form method="post" action="/admin/agents/lessons/${l.id?c}/delete" style="margin: 0"><button type="submit" class="chip">Delete</button></form>
            </div>
          </td>
          </#if>
        </tr>
      </#list>
      </tbody>
    </table>
    <#else>
    <p class="muted">No lessons yet. When the AI fixes a refused screen in the phone chat, it proposes one there.</p>
    </#if>
  </section>
  </#if>

  <#if hasTokens>
  <section class="card" id="tokens" style="margin-top: 20px">
    <h2 style="margin-top: 0">Agent tokens (MCP)<@layout.uid "admin:agents.tokens"/></h2>
    <p class="muted">Let your own AI agent (Claude Code, Cursor, any MCP client) read and write screens through MCP at <code>${endpoint}</code>. A token acts as you, with at most the role you give it: <strong>viewer</strong> reads, checks and renders screens; <strong>editor</strong> also saves drafts and publishes. Data source URLs and headers are never shown to agents.</p>
    <#if !canEdit>
    <p class="muted">Editors and admins can create agent tokens.</p>
    <#else>
    <#if tokenError?has_content><p class="error" role="alert">${tokenError}</p></#if>

    <#if createdToken?has_content>
    <div id="created-token">
      <h3>Token “${createdName}” created<@layout.uid "admin:agents.tokens.created"/></h3>
      <p class="ok" role="status">Copy it now: it is not stored and cannot be shown again.</p>
      <label for="token-value">Token</label>
      <div class="toolbar" style="margin: 4px 0 12px">
        <input id="token-value" type="text" readonly value="${createdToken}" style="flex: 1; font-family: var(--mono, monospace)">
        <button type="button" class="chip" data-copy="token-value">Copy</button>
      </div>
      <label for="token-command">Add it to Claude Code</label>
      <div class="toolbar" style="margin: 4px 0 0">
        <input id="token-command" type="text" readonly value="${command}" style="flex: 1; font-family: var(--mono, monospace)">
        <button type="button" class="chip" data-copy="token-command">Copy</button>
      </div>
      <p class="muted help">Other MCP clients: Streamable HTTP at <code>${endpoint}</code> with the header <code>Authorization: Bearer &lt;token&gt;</code>.</p>
    </div>
    </#if>

    <h3>Your tokens<@layout.uid "admin:agents.tokens.list"/></h3>
    <#if tokens?has_content>
    <table>
      <thead><tr><th>Name</th><th>Role</th><th>Token</th><th>Created</th><th>Expires</th><th>Last used</th><th></th></tr></thead>
      <tbody>
      <#list tokens as t>
        <tr>
          <td>${t.name}</td>
          <td>${t.role}</td>
          <td><code>${t.prefix}…</code></td>
          <td class="muted"><time datetime="${t.createdAtIso}" title="${t.createdAtExact}">${t.createdAt}</time></td>
          <td class="muted"><#if t.expiresAt?has_content><time datetime="${t.expiresAtIso}" title="${t.expiresAtExact}">${t.expiresAtExact}</time><#else>never</#if></td>
          <td class="muted"><#if t.lastUsedAt?has_content><time datetime="${t.lastUsedAtIso}" title="${t.lastUsedAtExact}">${t.lastUsedAt}</time><#else>never</#if></td>
          <td>
            <form method="post" action="/admin/agents/tokens/${t.id}/revoke" style="margin: 0">
              <button type="submit" class="danger" aria-label="Revoke ${t.name}">Revoke</button>
            </form>
          </td>
        </tr>
      </#list>
      </tbody>
    </table>
    <#else>
    <p class="muted">No tokens yet.</p>
    </#if>

    <h3>New token<@layout.uid "admin:agents.tokens.new"/></h3>
    <form method="post" action="/admin/agents/tokens">
      <div class="row">
        <div>
          <label for="token-name">Name</label>
          <input id="token-name" name="name" type="text" required maxlength="64" value="${newTokenName}" placeholder="claude-code on my laptop" autocomplete="off">
        </div>
        <div style="flex: 0 1 160px">
          <label for="token-role">Role</label>
          <select id="token-role" name="role" style="width: 100%">
            <#list roles as r><option value="${r}"<#if r == defaultRole> selected</#if>>${r}</option></#list>
          </select>
        </div>
        <div style="flex: 0 1 160px">
          <label for="token-validity">Valid for</label>
          <select id="token-validity" name="validity" style="width: 100%">
            <#list validities as v><option value="${v}"<#if v == "90"> selected</#if>><#if v == "never">no expiry<#else>${v} days</#if></option></#list>
          </select>
        </div>
      </div>
      <button type="submit">Create token</button>
    </form>
    </#if>
  </section>
  </#if>
</main>
<script>
  document.addEventListener("click", function (e) {
    const copy = e.target.closest("button[data-copy]");
    if (!copy) return;
    const input = document.getElementById(copy.dataset.copy);
    if (!input || !input.value || !navigator.clipboard) return;
    navigator.clipboard.writeText(input.value).then(function () {
      const orig = copy.textContent;
      copy.textContent = "Copied";
      setTimeout(function () { copy.textContent = orig; }, 1200);
    }).catch(function () {});
  });
</script>
</@layout.page>
