package dev.shizzi;

interface ITetherService {

    String start(boolean logging, String vpnMode, String wiredTethering, boolean isWifiHotspotOn, String dnsServers) = 0;

    void setLogging(boolean enabled) = 1;

    String stop() = 2;

    String releaseOrphanedDownstream(in String[] types) = 3;

    String getStatus() = 4;

    void clearLog() = 6;

    String checkCompatibility() = 7;

    int getContractVersion() = 10;

    // Shizuku calls this on an old helper when a new version starts or the app unbinds with remove.
    void destroy() = 16777114;
}
