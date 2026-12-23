#!/system/bin/sh
set -e
APP=/data/user/0/io.github.jackwener.dsh/files/home/batterylens
P=/data/local/tmp/memlens-tc/rootfs/data/data/com.termux/files/usr
export JAVA_HOME=$P/lib/jvm/java-21-openjdk
export LD_LIBRARY_PATH=$P/lib:$JAVA_HOME/lib:$JAVA_HOME/lib/server
export PATH=$JAVA_HOME/bin:$P/bin:$PATH
AJ=/data/local/tmp/memlens-tc/android.jar
APPDIR=$APP/app
B=$APPDIR/build
LIBS=$APPDIR/libs
CP="$AJ:$LIBS/shizuku-api.jar:$LIBS/shizuku-provider.jar:$LIBS/shizuku-aidl.jar:$LIBS/shizuku-shared.jar:$LIBS/annotation.jar"
rm -rf $B && mkdir -p $B/classes
cd $APPDIR

echo "[1/6] aapt"
aapt package -f -M AndroidManifest.xml -S res -I "$AJ" -F $B/app.unsigned.apk --min-sdk-version 26 --target-sdk-version 34

echo "[2/6] javac"
javac -source 8 -target 8 -encoding UTF-8 -classpath "$CP" -d $B/classes src/com/dsh/batterylens/*.java 2>&1 | grep -v "^warning:" | grep -v "^Note:" || true

echo "[3/6] d8"
java -cp $P/share/java/d8.jar com.android.tools.r8.D8 --lib "$AJ" --min-api 26 --output $B \
  $B/classes/com/dsh/batterylens/*.class \
  $LIBS/shizuku-api.jar $LIBS/shizuku-provider.jar $LIBS/shizuku-aidl.jar $LIBS/shizuku-shared.jar

echo "[4/6] package"
cd $B
jar uf app.unsigned.apk classes.dex

echo "[5/6] keystore + zipalign"
if [ ! -f $APP/keystore/battery.jks ]; then
  keytool -genkeypair -keystore $APP/keystore/battery.jks -alias battery -keyalg RSA -keysize 2048 -validity 10000 -storepass android -keypass android -dname "CN=BatteryLens, OU=Tools, O=DSH, L=Local, S=Local, C=CN" 2>&1 | tail -1
fi
zipalign -f 4 app.unsigned.apk app.aligned.apk

echo "[6/6] sign"
java -jar $P/share/java/apksigner.jar sign --ks $APP/keystore/battery.jks --ks-pass pass:android --key-pass pass:android --out $APP/BatteryLens-1.0.apk app.aligned.apk
chmod 644 $APP/BatteryLens-1.0.apk
ls -la $APP/BatteryLens-1.0.apk
