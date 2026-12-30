#!/bin/bash
# Builds N disposable test apps: com.killtest.tN labelled "KillTest N". Usage: build_testapps.sh N outdir
set -e
N=${1:-5}; OUT=${2:-/tmp/killtest}; SDK=${ANDROID_HOME:-/home/kgr/opencode-profile2/home/Android/Sdk}
BT=$SDK/build-tools/36.0.0; AJ=$SDK/platforms/android-36/android.jar
W=$(mktemp -d); mkdir -p $OUT $W/src/t $W/cls
cat > $W/src/t/Main.java <<J
package t;
public class Main extends android.app.Activity {
  @Override protected void onCreate(android.os.Bundle b){ super.onCreate(b); android.widget.TextView v=new android.widget.TextView(this); v.setText("test"); setContentView(v);} }
J
javac -source 17 -target 17 -cp $AJ -d $W/cls $W/src/t/Main.java 2>/dev/null
$BT/d8 --lib $AJ --output $W $W/cls/t/Main.class
if [ ! -f $OUT/ks.jks ]; then keytool -genkeypair -keystore $OUT/ks.jks -storepass android -keypass android -alias k -keyalg RSA -keysize 2048 -validity 3650 -dname CN=t >/dev/null 2>&1; fi
for i in $(seq 0 $((N-1))); do
  P=com.killtest.t$i
  cat > $W/AndroidManifest.xml <<M
<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="$P"><uses-sdk android:minSdkVersion="26" android:targetSdkVersion="34"/>
<application android:label="KillTest $i"><activity android:name="t.Main" android:exported="true"><intent-filter><action android:name="android.intent.action.MAIN"/><category android:name="android.intent.category.LAUNCHER"/></intent-filter></activity></application></manifest>
M
  $BT/aapt2 link -o $W/b.apk --manifest $W/AndroidManifest.xml -I $AJ >/dev/null
  cp $W/b.apk $W/c.apk; (cd $W && zip -q -j c.apk classes.dex)
  $BT/zipalign -f 4 $W/c.apk $W/d.apk
  $BT/apksigner sign --ks $OUT/ks.jks --ks-pass pass:android --key-pass pass:android --out $OUT/t$i.apk $W/d.apk
done
echo built $N
