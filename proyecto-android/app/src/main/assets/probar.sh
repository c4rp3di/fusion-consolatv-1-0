if grep -q ' /product/overlay ' /proc/mounts; then
  echo 'Ya esta montado: reinicia la caja antes de repetir'
  exit 1
fi
D=/data/local/tmp/overlay-webview
rm -rf $D && mkdir -p $D && cp -a /product/overlay/. $D/ &&
  cp "$1" $D/ZzConsolaWebView.apk && chmod 755 $D && chmod 644 $D/ZzConsolaWebView.apk &&
  chcon u:object_r:system_file:s0 $D $D/ZzConsolaWebView.apk &&
  mount -o bind $D /product/overlay || { echo 'FALLO: no se ha reiniciado nada'; exit 1; }
ls -l /product/overlay/ZzConsolaWebView.apk || exit 1
echo 'Montado. Reiniciando la interfaz...'
sleep 4
setprop ctl.restart zygote
