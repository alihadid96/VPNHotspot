package com.vpnhotspot.share.client;

/**
 * JNI bridge to hev-socks5-tunnel (MIT license). The native library registers these
 * methods on this exact class name, so it must not be renamed or obfuscated.
 */
public final class TProxyService {
    static {
        System.loadLibrary("hev-socks5-tunnel");
    }

    private TProxyService() {}

    public static native boolean TProxyStartService(String configPath, int fd);

    public static native boolean TProxyStopService();

    public static native boolean TProxyIsRunning();

    /** [txPackets, txBytes, rxPackets, rxBytes] */
    public static native long[] TProxyGetStats();
}
