#!/system/bin/sh
# Instantané de l'état veille / écran / USB / QF (tools/sleep-session.ps1). Usage : snapshot.sh <nom>
D=/data/local/tmp/cl_sleep
mkdir -p $D
OUT=$D/snap_$1.txt
{
    echo "=== $1 : $(date) ; uptime $(cat /proc/uptime)"
    echo "--- proprietes QF / boot"
    getprop | grep -E "qf|\.xl\.|boot\.reason|sleep"
    echo "--- luminosite Android"
    settings get system screen_brightness
    settings get system screen_brightness_mode
    echo "--- retroeclairage (sysfs)"
    for f in /sys/class/backlight/*/brightness /sys/class/backlight/*/actual_brightness /sys/class/backlight/*/bl_power /sys/class/backlight/*/max_brightness; do
        [ -f $f ] && echo "$f = $(cat $f)"
    done
    echo "--- power"
    dumpsys power | grep -E "mWakefulness=|mHoldingWakeLockSuspendBlocker|mHoldingDisplaySuspendBlocker|mScreenBrightnessSetting|Display Power: state|PARTIAL_WAKE_LOCK|FULL_WAKE_LOCK|SCREEN_"
    echo "--- display"
    dumpsys display | grep -E "mScreenState|mScreenBrightness|mActualBacklight|mGlobalDisplayState|mPendingScreenOff|Display Power"
    echo "--- veille noyau"
    cat /d/suspend_stats 2>/dev/null || cat /sys/kernel/debug/suspend_stats 2>/dev/null
    echo "--- alimentation (power_supply : tension batterie / ACC si exposee)"
    for d in /sys/class/power_supply/*; do
        [ -d $d ] && echo "$d :" && cat $d/uevent 2>/dev/null
    done
    echo "--- verrous de reveil noyau poses (wake_lock)"
    cat /sys/power/wake_lock 2>/dev/null
    echo "--- USB"
    for d in /sys/bus/usb/devices/*; do
        [ -f $d/idVendor ] && echo "$d $(cat $d/idVendor):$(cat $d/idProduct) $(cat $d/product 2>/dev/null) runtime=$(cat $d/power/runtime_status 2>/dev/null)"
    done
    dumpsys usb | grep -iE "device|host|connected" | head -40
    echo "--- CarLauncher"
    pidof com.rguilbeau.carlauncher
    dumpsys activity activities | grep -m3 -E "mResumedActivity|topResumedActivity"
} > $OUT 2>&1
cat $OUT
