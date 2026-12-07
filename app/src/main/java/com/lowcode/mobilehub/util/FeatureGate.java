package com.lowcode.mobilehub.util;

/**
 * 功能开关：扫描局域网属于「隐藏功能」，默认不显示，
 * 在首页标题上连点 6 次解锁；解锁状态只在本进程内有效，重启后重新隐藏。
 */
public final class FeatureGate {

    private static boolean scanUnlocked = false;

    private FeatureGate() {
    }

    public static boolean isScanUnlocked() {
        return scanUnlocked;
    }

    public static void unlockScan() {
        scanUnlocked = true;
    }
}