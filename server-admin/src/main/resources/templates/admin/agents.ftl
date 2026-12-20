<#import "_layout.ftl" as layout>
<@layout.page title="Agents" user=user role=role>
<main class="wide">
  <div class="editor-head">
    <h1>Agents <@layout.uid "admin:agents.header"/></h1>
    <#if notice?has_content><span class="ok header-notice">${notice}</span></#if>
  </div>
  <p class="muted" style="margin-top:0">Agent tokens for <strong>${app.name}</strong> (<code>${app.slug}</code>). Server-wide AI providers and AI lessons live in <a href="/admin/server">Server settings</a>.</p>

  <#if hasTokens!false>
  <section class="card" id="tokens">
    <h2 style="margin-top: 0">Agent tokens (MCP) <@layout.uid "admin:agents.tokens"/></h2>
    <p class="muted" style="margin-top: 0">Connect Claude Code or another MCP client to <code>${endpoint}</code> with a personal token bound to this app.</p>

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
                  <form method="post" action="${appBase}/agents/tokens/${t.id}/revoke" style="margin: 0">
                    <button type="submit" class="chip" aria-label="Revoke ${t.name}" style="margin: 0">Revoke</button>
                  </form>
                </td>
              </tr>
            </#list>
          </tbody>
        </table>
      </#if>

      <#if tokenError?has_content><p class="error">${tokenError}</p></#if>
      <form method="post" action="${appBase}/agents/tokens">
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
</main>
</@layout.page>
