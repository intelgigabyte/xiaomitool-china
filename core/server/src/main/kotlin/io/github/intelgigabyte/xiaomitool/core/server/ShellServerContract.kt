package io.github.intelgigabyte.xiaomitool.core.server

/**
 * Lifecycle state of the shell-uid helper server process.
 */
sealed interface ShellServerState {
    data object Stopped : ShellServerState
    data object Starting : ShellServerState
    data class Running(val uid: Int, val version: Int) : ShellServerState
    data class Died(val reason: String) : ShellServerState
}

object ShellServerConstants {
    const val PROTOCOL_VERSION = 1
    const val SHELL_UID = 2000
}
