am force-stop dev.swingrdp.phase2.host
am force-stop dev.swingrdp.phase2.runtime
am start -W -n dev.swingrdp.phase2.runtime/com.nextvm.app.SwingRdpStageOneActivity --ez remote true
sleep 2.8
am start -W -n dev.swingrdp.phase2.host/.ProbeActivity
sleep .18
dumpsys window windows >/data/local/tmp/sw-follow-layout.txt
coords=$(sed -n '/Window #[0-9]* Window{.*dev.swingrdp.phase2.host.*ProbeActivity/,/Frames: parent=/{ /Frames: parent=/s/.*parent=\[\([0-9]*\),\([0-9]*\)\]\[\([0-9]*\),\([0-9]*\)\].*/\1 \2 \3 \4/p; }' /data/local/tmp/sw-follow-layout.txt | head -1)
set -- $coords
if [ "$#" -ne 4 ]; then exit 4; fi
px=$((($1+$3-540)/2))
py=$(($4-620))
input tap $((px+94)) $((py+41))
sleep .11
input tap $((px+102)) $((py+224))
sleep .25
dumpsys window windows >/data/local/tmp/sw-follow-op-before.txt
task=$(sed -n '/Window #[0-9]* Window{.*com.kakuritu.wingrdpad.vn.MainActivity/{n;s/.*rootTaskId=\([0-9]*\).*/\1/p;}' /data/local/tmp/sw-follow-op-before.txt | head -1)
if [ -z "$task" ]; then exit 5; fi
echo "host pid before:"
pidof dev.swingrdp.phase2.host
am task focus "$task"
sleep .23
dumpsys window windows >/data/local/tmp/sw-follow-op-front.txt
box=$(sed -n '/Window #[0-9]* Window{.*com.kakuritu.wingrdpad.vn.MainActivity/,/Frames: parent=/{ /Frames: parent=/s/.* frame=\[\([0-9]*\),\([0-9]*\)\]\[\([0-9]*\),\([0-9]*\)\].*/\1 \2 \3 \4/p; }' /data/local/tmp/sw-follow-op-front.txt | head -1)
set -- $box
if [ "$#" -ne 4 ]; then exit 6; fi
echo "dialog frame $box"
input tap $(($1+165)) $(($2+87))
sleep .12
input text SWing4Test
sleep .18
screencap -p /data/local/tmp/sw-follow-typed.png
dumpsys window windows >/data/local/tmp/sw-follow-op-typed.txt
box=$(sed -n '/Window #[0-9]* Window{.*com.kakuritu.wingrdpad.vn.MainActivity/,/Frames: parent=/{ /Frames: parent=/s/.* frame=\[\([0-9]*\),\([0-9]*\)\]\[\([0-9]*\),\([0-9]*\)\].*/\1 \2 \3 \4/p; }' /data/local/tmp/sw-follow-op-typed.txt | head -1)
set -- $box
if [ "$#" -ne 4 ]; then exit 7; fi
input tap $(($3-136)) $(($4-47))
sleep .25
dumpsys window windows >/data/local/tmp/sw-follow-op-closed.txt
screencap -p /data/local/tmp/sw-follow-closed.png
echo "host pid after:"
pidof dev.swingrdp.phase2.host
