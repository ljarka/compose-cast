<#import "_layout.ftl" as layout>
<@layout.page title=title user=user role=role>
<main class="wide">
  <h1>Navigation<@layout.uid "admin:navigation.header"/></h1>
  <p class="muted">The app's bottom navigation bar. The app draws it natively, outside the screens; each tab opens a published screen and keeps its own back stack. Two to five tabs, or none for no bar. A screen hides the bar with <code>"bottomBar": false</code> and sets its top app bar with <code>"toolbar"</code> (see the Screen JSON format).</p>
  <#if saved><p class="ok" role="status">Saved. Apps get the new navigation the next time they start.</p></#if>
  <#if problems?has_content>
    <div class="card"><p class="error" role="alert">Not saved:</p>
      <ul class="problems"><#list problems as p><li><code>${p}</code></li></#list></ul></div>
  </#if>
  <#if !canEdit><p class="muted">Editors and admins can change the navigation.</p></#if>
  <form class="card" method="post" action="${appBase}/navigation">
    <h2 style="margin-top: 0">Tabs<@layout.uid "admin:navigation.tabs"/></h2>
    <table>
      <thead><tr><th>#</th><th>Label</th><th>Icon</th><th>Screen</th></tr></thead>
      <tbody>
      <#list rows as row>
        <tr>
          <td>${row?index + 1}</td>
          <td><input id="label${row?index}" name="label${row?index}" value="${row.label}" maxlength="40" aria-label="Tab ${row?index + 1} label"<#if !canEdit> readonly</#if>></td>
          <td>
            <select id="icon${row?index}" name="icon${row?index}" aria-label="Tab ${row?index + 1} icon"<#if !canEdit> disabled</#if>>
              <option value="">—</option>
              <#list icons as icon><option value="${icon}"<#if icon == row.icon> selected</#if>>${icon}</option></#list>
            </select>
          </td>
          <td>
            <select id="screen${row?index}" name="screen${row?index}" aria-label="Tab ${row?index + 1} screen"<#if !canEdit> disabled</#if>>
              <option value="">—</option>
              <#list screens as s><option value="${s}"<#if s == row.screen> selected</#if>>${s}</option></#list>
              <#if row.screen?has_content && !screens?seq_contains(row.screen)><option value="${row.screen}" selected>${row.screen} (not published)</option></#if>
            </select>
          </td>
        </tr>
      </#list>
      </tbody>
    </table>
    <p class="muted">Icons are names from a fixed catalog that the SDK maps to Material icons, so nothing is downloaded. The first tab is where the app starts. Clear a row to remove its tab.</p>
    <#if canEdit><button type="submit">Save navigation</button></#if>
  </form>
</main>
</@layout.page>
