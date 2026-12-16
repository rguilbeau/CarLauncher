#!/system/bin/sh
# Enregistrement autonome sur la tablette pendant une séance veille / réveil (tools/sleep-session.ps1).
# Lancé en root par le démon CarLauncher (survit à la coupure du Wi-Fi / d'adb pendant la veille).
#   record.sh start   démarre logcat (tous les tampons), le noyau (kmsg) et un relevé toutes les 2 s
#   record.sh stop    arrête tout
D=/data/local/tmp/cl_sleep

case "$1" in
start)
    mkdir -p $D
    # En boucle : au réveil, logd peut redémarrer (« logd will reinit by reboot:systemtime changed »),
    # ce qui coupe logcat ; on le relance aussitôt (le fichier est complété, pas écrasé)
    (
        while true; do
            logcat -b all -v threadtime -f $D/logcat.txt -r 16384 -n 6 >/dev/null 2>&1
            echo "$(date '+%m-%d %H:%M:%S') logcat relance" >> $D/record.out
            sleep 1
        done
    ) &
    echo $! > $D/pids
    cat /proc/kmsg > $D/kmsg.txt 2>&1 &
    echo $! >> $D/pids
    # Relevé : un trou dans les heures = la tablette dormait. bl = rétroéclairage (sysfs),
    # acc / blopen = vus par le framework QF, usb = périphériques présents (CANable ad50:60c4)
    (
        while true; do
            bl=$(cat /sys/class/backlight/*/brightness 2>/dev/null | tr '\n' ' ')
            usb=""
            for d in /sys/bus/usb/devices/*; do
                [ -f $d/idVendor ] && usb="$usb$(cat $d/idVendor):$(cat $d/idProduct) "
            done
            echo "$(date '+%m-%d %H:%M:%S') up=$(cut -d' ' -f1 /proc/uptime) bl=[$bl] acc=$(getprop sys.qf.is.acc.on) blopen=$(getprop sys.qf.is.backlight.open) screen=$(dumpsys power 2>/dev/null | grep -m1 mWakefulness= | tr -d ' ') usb=[$usb]"
            sleep 2
        done
    ) >> $D/heartbeat.txt 2>&1 &
    echo $! >> $D/pids
    echo "record started"
    ;;
stop)
    for p in $(cat $D/pids 2>/dev/null); do kill $p 2>/dev/null; done
    pkill -f "cat /proc/kmsg" 2>/dev/null
    pkill -f "logcat -b all -v threadtime -f $D/logcat.txt" 2>/dev/null
    chmod -R a+rX $D
    echo "record stopped"
    ;;
esac
