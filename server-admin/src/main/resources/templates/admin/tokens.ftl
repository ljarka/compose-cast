<#import "_layout.ftl" as layout>
<@layout.page title=title user=user role=role>
<main class="wide">
  <h1>Agent tokens<@layout.uid "admin:tokens.header"/></h1>
  <p class="muted">Let your AI agent (Claude Code, Cursor, any MCP client) read and write screens through MCP at <code>${endpoint}</code>. A token acts as you, with at most the role you give it: <strong>viewer</strong> reads, checks and renders screens; <strong>editor</strong> also saves drafts and publishes. Data source URLs and headers are never shown to agents.</p>
  <#if notice?has_content><p class="ok" role="status">${notice}</p></#if>
  <#if error?has_content><p class="error" role="alert">${error}</p></#if>

  <#if createdToken?has_content>
  <section class="card" id="created-token">
    <h2 style="margin-top: 0">Token “${createdName}” created<@layout.uid "admin:tokens.created"/></h2>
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
  </section>
  </#if>

  <h2>Your tokens<@layout.uid "admin:tokens.list"/></h2>
  <div class="card">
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
            <form method="post" action="/admin/tokens/${t.id}/revoke" style="margin: 0">
              <button type="submit" class="danger" aria-label="Revoke ${t.name}">Revoke</button>
            </form>
          </td>
        </tr>
      </#list>
      </tbody>
    </table>
    <#else>
    <p class="muted" style="margin: 0">No tokens yet.</p>
    </#if>
  </div>

  <h2>New token<@layout.uid "admin:tokens.new"/></h2>
  <form class="card" method="post" action="/admin/tokens">
    <div class="row">
      <div>
        <label for="token-name">Name</label>
        <input id="token-name" name="name" type="text" required maxlength="64" value="${newName}" placeholder="claude-code on my laptop" autocomplete="off">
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
