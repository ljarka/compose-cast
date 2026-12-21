<#import "_layout.ftl" as layout>
<#macro color field label value="" optional=false>
  <div>
    <label for="${field}">${label}<#if optional> <span class="muted">(optional)</span></#if></label>
    <input id="${field}" name="${field}" value="${value}" data-color-picker="true" placeholder="<#if optional>built-in default<#else>#RRGGBB</#if>"<#if !isAppAdmin> readonly</#if>>
  </div>
</#macro>
<@layout.page title=title user=user role=role>
<main class="wide">
  <h1>Settings<@layout.uid "admin:settings.header"/></h1>
  <#if saved><p class="ok" role="status">Saved. Apps get the new brand from their next request.</p></#if>
  <#if accessUpdated!false><p class="ok" role="status">Team access updated.</p></#if>
  <#if problems?has_content>
    <div class="card"><p class="error" role="alert">Not saved:</p>
      <ul class="problems"><#list problems as p><li><code>${p}</code></li></#list></ul></div>
  </#if>
  <#if !isAppAdmin><p class="muted">Only admins can change settings.</p></#if>
  <form class="card" method="post" action="${appBase}/settings" enctype="multipart/form-data">
    <h2>App<@layout.uid "admin:settings.app"/></h2>
    <div class="row">
      <div><label for="slug">Slug (cannot be changed)</label><input id="slug" value="${slug}" readonly></div>
      <div><label for="name">App name</label><input id="name" name="name" required value="${brand.name}"<#if !isAppAdmin> readonly</#if>></div>
      <div><label for="applicationId">Application id</label><input id="applicationId" name="applicationId" value="${applicationId}" placeholder="com.example.app"<#if !isAppAdmin> readonly</#if>></div>
      <div><label for="serverUrl">Server URL</label><input id="serverUrl" name="serverUrl" value="${serverUrl}" placeholder="https://app.example.com/${slug}"<#if !isAppAdmin> readonly</#if>></div>
    </div>
    <p class="muted">The display name is shown in <code>/apps</code> and <code>/brand</code>. The slug is part of the app's URL and cannot be changed.</p>

    <h2>Brand colors<@layout.uid "admin:settings.brand"/></h2>
    <div class="row">
      <@color "primaryColor" "Primary" brand.primaryColor/>
      <@color "secondaryColor" "Secondary" brand.secondaryColor/>
      <@color "backgroundColor" "Background" brand.backgroundColor/>
    </div>
    <div class="row">
      <@color "surfaceColor" "Surface (cards)" brand.surfaceColor true/>
      <@color "textColor" "Text" brand.textColor true/>
      <@color "outlineColor" "Outline (dividers)" brand.outlineColor true/>
    </div>
    <p class="muted">Colors as <code>#RRGGBB</code> or <code>#AARRGGBB</code>. Saving re-renders every screen with them.</p>

    <h2>Brand colors (Dark mode)<@layout.uid "admin:settings.brandDark"/></h2>
    <div class="row">
      <@color "darkPrimaryColor" "Primary" brand.darkPrimaryColor!"" true/>
      <@color "darkSecondaryColor" "Secondary" brand.darkSecondaryColor!"" true/>
      <@color "darkBackgroundColor" "Background" brand.darkBackgroundColor!"" true/>
    </div>
    <div class="row">
      <@color "darkSurfaceColor" "Surface (cards)" brand.darkSurfaceColor!"" true/>
      <@color "darkTextColor" "Text" brand.darkTextColor!"" true/>
      <@color "darkOutlineColor" "Outline (dividers)" brand.darkOutlineColor!"" true/>
    </div>
    <p class="muted">Optional dark-mode overrides. Empty fields use built-in dark defaults automatically when the phone is in dark mode.</p>

    <#if isAppAdmin>
    <h2>App events<@layout.uid "admin:settings.events"/></h2>
    <div class="row">
      <div><label for="webhookUrl">Webhook URL <span class="muted">(optional)</span></label><input id="webhookUrl" name="webhookUrl" value="${webhookUrl}" placeholder="https://api.example.com/app-events"></div>
      <div><label for="webhookHeader">Header <span class="muted">(optional)</span></label><input id="webhookHeader" name="webhookHeader" value="${webhookHeader}" placeholder="Authorization: Bearer {{secret.WEBHOOK}}"></div>
    </div>
    <p class="muted">Buttons with an <code>event</code> action send <code>{app, name, args, screen, clientId}</code> here. The answer may be <code>{"action": {"type": "navigate", "screen": "thanks"}}</code>. <code>{{secret.NAME}}</code> reads <code>COMPOSECAST_SECRET_NAME</code>.</p>
    </#if>

    <p class="muted">Server-wide AI providers, AI lessons and Debug mode live under <a href="/admin/server">Server settings</a>. Agent tokens are server-wide: <a href="/admin/agents">Agents</a>.</p>

    <#if isAppAdmin>
      <button type="submit">Save settings</button>
    </#if>
  </form>

  <#if isAppAdmin>
  <section class="card" id="access" style="margin-top: 24px">
    <h2 style="margin-top: 0">Team access<@layout.uid "admin:settings.access"/></h2>
    <p class="muted" style="margin-top: 0">Every signed-in user can view this app read-only. Grant <strong>editor</strong> or <strong>admin</strong> access below to allow editing.</p>
    <#if members?size != 0>
      <table style="margin-bottom: 16px">
        <thead><tr><th>User</th><th>App role</th><th></th></tr></thead>
        <tbody>
          <#list members as m>
            <tr>
              <td><code>${m.email}</code></td>
              <td><span class="status status-published">${m.role}</span></td>
              <td style="text-align:right">
                <form method="post" action="${appBase}/members/${m.userId?c}/remove" style="margin:0">
                  <button type="submit" class="chip" style="margin:0">Revoke</button>
                </form>
              </td>
            </tr>
          </#list>
        </tbody>
      </table>
    </#if>
    <#if assignableUsers?size != 0>
      <form method="post" action="${appBase}/members" class="row">
        <div>
          <label for="member-user">Account</label>
          <select id="member-user" name="userId" style="width:100%;padding:8px 10px;font:14px var(--mono);background:var(--bg);color:inherit;border:1px solid var(--line-strong);border-radius:4px">
            <#list assignableUsers as u><option value="${u.id?c}">${u.email}</option></#list>
          </select>
        </div>
        <div style="flex:0 1 160px">
          <label for="member-role">App role</label>
          <select id="member-role" name="role" style="width:100%;padding:8px 10px;font:14px var(--mono);background:var(--bg);color:inherit;border:1px solid var(--line-strong);border-radius:4px">
            <option value="editor">editor</option>
            <option value="admin">admin</option>
          </select>
        </div>
        <div style="flex:0 0 auto"><button type="submit">Grant access</button></div>
      </form>
    <#else>
      <p class="muted" style="margin-bottom:0">No non-admin accounts to assign. Server admins already have full access to every app.</p>
    </#if>
  </section>
  </#if>
</main>
</@layout.page>
