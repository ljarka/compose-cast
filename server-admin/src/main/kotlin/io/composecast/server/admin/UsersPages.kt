package io.composecast.server.admin

import io.composecast.server.store.AppStore
import io.composecast.server.store.UserStore
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.freemarker.respondTemplate
import io.ktor.server.request.receiveParameters
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import io.ktor.server.sessions.get
import io.ktor.server.sessions.sessions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Admin-only user management (`/admin/users`): list accounts with roles and last login, add new
 * accounts with a temporary password, change roles, reset passwords, and delete accounts (the last
 * admin cannot be demoted or removed).
 */
internal fun Route.usersPages(auth: AdminAuth, apps: AppStore) {
    route("/users") {
        get {
            if (call.adminUser.role != Role.ADMIN) return@get call.respond(HttpStatusCode.Forbidden)
            val notice = NOTICES.entries.firstOrNull { it.key in call.request.queryParameters }?.value.orEmpty()
            call.usersPage(auth, apps, notice = notice)
        }
        post {
            if (call.adminUser.role != Role.ADMIN) return@post call.respond(HttpStatusCode.Forbidden)
            val form = call.receiveParameters()
            val email = form["email"].orEmpty().trim()
            val roleId = form["role"].orEmpty().trim()
            val password = form["password"].orEmpty()
            val role = Role.of(roleId)?.takeIf { it in SERVER_ROLES }
            val error = when {
                role == null -> ROLE_HINT
                auth.findByEmail(email) != null -> "An account for '$email' already exists."
                else -> try {
                    withContext(Dispatchers.Default) { auth.createUser(email, password, role) }
                    null
                } catch (e: IllegalArgumentException) {
                    e.message ?: "Invalid account details."
                }
            }
            if (error != null) {
                call.response.status(HttpStatusCode.UnprocessableEntity)
                return@post call.usersPage(
                    auth,
                    apps,
                    error = error,
                    newEmail = email,
                    newRole = roleId.ifEmpty {
                        Role.VIEWER.id
                    },
                )
            }
            call.seeOther("/admin/users?created")
        }
        route("/{id}") {
            userMemberRoutes(auth, apps)
        }
    }
}

private fun Route.userMemberRoutes(auth: AdminAuth, apps: AppStore) {
    post("/role") {
        if (call.adminUser.role != Role.ADMIN) return@post call.respond(HttpStatusCode.Forbidden)
        val id = call.parameters["id"]?.toIntOrNull()
            ?: return@post call.respond(HttpStatusCode.NotFound)
        val role = Role.of(call.receiveParameters()["role"].orEmpty().trim())?.takeIf { it in SERVER_ROLES }
        if (role == null) {
            call.response.status(HttpStatusCode.UnprocessableEntity)
            return@post call.usersPage(auth, apps, error = ROLE_HINT)
        }
        val updated = try {
            auth.updateRole(id, role)
        } catch (e: UserStore.LastAdminException) {
            call.response.status(HttpStatusCode.UnprocessableEntity)
            return@post call.usersPage(
                auth,
                apps,
                error = e.message ?: "Cannot change the role of the last admin.",
            )
        }
        if (!updated) return@post call.respond(HttpStatusCode.NotFound)
        call.seeOther("/admin/users?roleUpdated")
    }
    post("/apps") {
        if (call.adminUser.role != Role.ADMIN) return@post call.respond(HttpStatusCode.Forbidden)
        val id = call.parameters["id"]?.toIntOrNull()
            ?: return@post call.respond(HttpStatusCode.NotFound)
        if (auth.findUser(id) == null) return@post call.respond(HttpStatusCode.NotFound)
        val form = call.receiveParameters()
        val slug = form["app"].orEmpty().trim()
        val appRole = form["role"].orEmpty().trim()
        if (apps.get(slug) == null) return@post call.respond(HttpStatusCode.NotFound)
        when (appRole) {
            "", Role.VIEWER.id -> apps.removeMember(slug, id)
            Role.EDITOR.id, Role.ADMIN.id -> apps.setMember(slug, id, appRole)
            else -> {
                call.response.status(HttpStatusCode.UnprocessableEntity)
                return@post call.usersPage(auth, apps, error = "Choose a valid app role.")
            }
        }
        call.seeOther("/admin/users?accessUpdated")
    }
    post("/password") {
        if (call.adminUser.role != Role.ADMIN) return@post call.respond(HttpStatusCode.Forbidden)
        val id = call.parameters["id"]?.toIntOrNull()
            ?: return@post call.respond(HttpStatusCode.NotFound)
        if (auth.findUser(id) == null) return@post call.respond(HttpStatusCode.NotFound)
        val password = call.receiveParameters()["password"].orEmpty()
        val keepToken = if (id == call.adminUser.id) call.sessions.get<AdminSession>()?.token else null
        val error = try {
            withContext(Dispatchers.Default) { auth.resetPassword(id, password, keepSessionToken = keepToken) }
            null
        } catch (e: IllegalArgumentException) {
            e.message ?: "Invalid password."
        }
        if (error != null) {
            call.response.status(HttpStatusCode.UnprocessableEntity)
            return@post call.usersPage(auth, apps, error = error)
        }
        call.seeOther("/admin/users?passwordReset")
    }
    post("/delete") {
        if (call.adminUser.role != Role.ADMIN) return@post call.respond(HttpStatusCode.Forbidden)
        val id = call.parameters["id"]?.toIntOrNull()
            ?: return@post call.respond(HttpStatusCode.NotFound)
        val deleted = try {
            auth.deleteUser(id)
        } catch (e: UserStore.LastAdminException) {
            call.response.status(HttpStatusCode.UnprocessableEntity)
            return@post call.usersPage(auth, apps, error = e.message ?: "Cannot remove the last admin.")
        }
        if (!deleted) return@post call.respond(HttpStatusCode.NotFound)
        call.seeOther("/admin/users?deleted")
    }
}

private val NOTICES = mapOf(
    "created" to "Account created. Share the temporary password with the user.",
    "roleUpdated" to "Role updated.",
    "accessUpdated" to "App access updated.",
    "passwordReset" to "Password updated. Other active sessions for this user were signed out.",
    "deleted" to "Account removed.",
)

private suspend fun ApplicationCall.usersPage(
    auth: AdminAuth,
    apps: AppStore,
    notice: String = "",
    error: String = "",
    newEmail: String = "",
    newRole: String = Role.VIEWER.id,
) {
    val accounts = auth.listUsers()
    val allApps = apps.list()
    val adminCount = accounts.count { it.role == Role.ADMIN }
    respondTemplate(
        "admin/users.ftl",
        page("Users") + mapOf(
            "users" to accounts.map { u ->
                val memberships = apps.membershipsFor(u.id).associate { it.appId to it.role }
                mapOf(
                    "id" to u.id,
                    "email" to u.email,
                    "role" to u.role.id,
                    "isSelf" to (u.id == adminUser.id),
                    "isLastAdmin" to (u.role == Role.ADMIN && adminCount <= 1),
                    "memberships" to memberships,
                    *timeFields("lastLoginAt", u.lastLoginAt).toTypedArray(),
                )
            },
            "apps" to allApps.map { mapOf("slug" to it.slug, "name" to it.name) },
            "roles" to SERVER_ROLES.map { it.id },
            "appRoles" to listOf(Role.VIEWER.id, Role.EDITOR.id, Role.ADMIN.id),
            "minPasswordLength" to AdminAuth.MIN_PASSWORD_LENGTH,
            "notice" to notice,
            "error" to error,
            "newEmail" to newEmail,
            "newRole" to newRole,
        ),
    )
}

/**
 * Server roles (ADR 0062 §8): `admin` (every app and the server) or `viewer`; editing is granted per
 * app. A global `editor` (pre-v9 accounts) edits nothing by itself, so it can no longer be chosen.
 */
private val SERVER_ROLES = listOf(Role.VIEWER, Role.ADMIN)

private const val ROLE_HINT =
    "Choose a server role: viewer or admin. Give edit rights per app in the App access column."
