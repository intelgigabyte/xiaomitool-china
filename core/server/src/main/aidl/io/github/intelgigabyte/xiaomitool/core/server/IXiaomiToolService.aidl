package io.github.intelgigabyte.xiaomitool.core.server;

/**
 * Binder IPC contract exposed by the shell-uid (uid=2000) app_process helper server
 * (Shizuku-style architecture, full runtime implementation in Phase 4).
 */
interface IXiaomiToolService {
    int getVersion();
    int getUid();
    String executeCommand(String command);
    void destroy();
}
