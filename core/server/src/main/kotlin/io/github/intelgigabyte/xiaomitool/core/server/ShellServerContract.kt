package io.github.intelgigabyte.xiaomitool.core.server

/**
 * Lifecycle state of the shell-uid helper server / Shizuku UserService daemon.
 */
sealed interface ShellServerState {
    data object Stopped : ShellServerState
    data object Starting : ShellServerState
    data class Running(
        val uid: Int,
        val version: Int,
        val fcmGuardEnabled: Boolean = false,
        val guardRepairCount: Int = 0,
    ) : ShellServerState
    data class Died(val reason: String) : ShellServerState
}

object ShellServerConstants {
    const val PROTOCOL_VERSION = 2
    const val SHELL_UID = 2000
    const val USER_SERVICE_TAG = "xiaomitool_privilege_guard"
    const val USER_SERVICE_PROCESS_SUFFIX = "xt_guard"
}
