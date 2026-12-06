#!/usr/bin/env bash
# 生成签名 keystore（Linux/macOS）
set -e

KEYSTORE="release.keystore"
ALIAS="canteen_menu"
STORE_PASS="canteen123456"
KEY_PASS="canteen123456"

KEYTOOL=$(command -v keytool || true)
if [ -z "$KEYTOOL" ]; then
    echo "未找到 keytool，请先安装 JDK"
    exit 1
fi

"$KEYTOOL" -genkeypair -v \
    -keystore "$KEYSTORE" \
    -alias "$ALIAS" \
    -keyalg RSA -keysize 2048 -validity 10000 \
    -storepass "$STORE_PASS" -keypass "$KEY_PASS" \
    -dname "CN=Canteen Menu, OU=Canteen, O=Canteen, L=Meihekou, ST=Jilin, C=CN"

cat > keystore.properties <<EOF
storeFile=$KEYSTORE
storePassword=$STORE_PASS
keyAlias=$ALIAS
keyPassword=$KEY_PASS
EOF

echo "keystore 生成成功：$KEYSTORE"
echo "keystore.properties 已生成"
