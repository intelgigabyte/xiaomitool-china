package io.github.intelgigabyte.xiaomitool.core.server;

/**
 * Binder IPC contract exposed by our shell-uid (uid=2000) Shizuku UserService / app_process daemon.
 * Note: transaction 16777114 (FIRST_CALL_TRANSACTION + 16777114 = 16777115) is mandated by Shizuku
 * for UserService lifecycle destruction.
 */
interface IXiaomiToolService {
    void destroy() = 16777114;
    int getVersion() = 1;
    int getUid() = 2;
    String executeCommand(String command) = 3;
    long writeFileChunk(String remotePath, in byte[] data, boolean append) = 4;
    void setHyperOsFcmGuardEnabled(boolean enabled, in String[] protectedPackages) = 5;
    boolean isHyperOsFcmGuardEnabled() = 6;
    int getGuardRepairCount() = 7;
}
