---
name: essayer-sur-android
description: Essaie l'appli sur un Android 8.1 émulé, avec carte SD virtuelle, touches et captures d'écran. À utiliser après un changement que les tests ne voient pas bien (horloges 3D, démarrage, carte SD, flux, veille, installation) ou pour voir l'appli tourner sans le cadre.
---

# Essayer sur un vrai Android 8.1

Les tests simulent Android. L'émulateur, lui, a trouvé des plantages qu'ils avaient laissés passer.

```bash
export ANDROID_HOME=/opt/android-sdk ANDROID_SERIAL=emulator-5580   # adapte le dossier du SDK
node tools/emulateur.mjs demarrer                                  # 2 min sans accélération, à lancer en arrière-plan
./gradlew assembleRelease && node tools/cadre.mjs installer --serie emulator-5580
node tools/emulateur.mjs carte <dossier de photos>                 # jamais de vraies photos de famille
node tools/emulateur.mjs toucher "Réglages"                        # sans texte : liste ce qui est affiché
node tools/cadre.mjs capture /tmp/ecran.png --serie emulator-5580  # puis regarde l'image
node tools/emulateur.mjs arreter
```

- **Ouvrir le menu** : `adb shell input tap 640 200`, puis `toucher "Horloge"` ou `toucher "Volets 3D"`. Il se referme seul
  après 20 s, et un second appui au même endroit le ferme aussi.
- **Glisser** (photo ou cadran suivant) : `adb shell input swipe 900 300 300 300 200`.
- **Télécommande** : `adb forward tcp:18081 tcp:8080`, puis `http://127.0.0.1:18081`. Le code est dans le menu « Téléphone ».
- **Flux ou page web d'ici** : depuis l'émulateur, cet ordinateur s'appelle `10.0.2.2`.
- **Plantage** : `adb logcat -b crash -d`.
- **Extinction** : règle des heures fixes à quelques minutes, ou les trains sur « 5 min », puis surveille
  `adb shell dumpsys power | grep -E "Display Power|BrightnessOverrideFromWindow"`. Écran noir : `ON` et 0. Écran coupé : `OFF`
  une minute après, et `input tap` ne le rallume pas, `input keyevent KEYCODE_WAKEUP` si.
- **Redémarrage** : `adb reboot`. L'appli doit revenir seule.
- **Mise à jour** : dans une copie du projet, mets `http://10.0.2.2:8123` dans `Releases.SITE`. Installe cette version, ajoute un
  commit, recompile, puis `node tools/publier.mjs <dossier>`. Range ses fichiers en `latest/download/version.json` et
  `download/v<numéro>/cadre.apk`, sers le tout sur le port 8123, et touche « Chercher maintenant ». Sans
  `node tools/cadre.mjs automatiser`, Android pose une question avant d'installer. L'émulateur garde ensuite cette version, plus
  récente que la vraie : `restaurer --desinstaller` avant de remettre celle du projet.
- **Trains** : ici, « n'arrive pas à ouvrir une liaison sûre » est normal. Île-de-France Mobilités n'accepte que TLS 1.3, et le
  navigateur intégré de l'émulateur (61, de 2017) ne le parle pas plus que son Android. Celui du cadre, si. Pour voir des
  horaires, enregistre une réponse avec `curl`, sers-la sur cet ordinateur, et mets `http://10.0.2.2:<port>/` dans
  `TrainRepository.url` d'une copie du projet.
- **Navigateur intégré récent** (101) : celui de l'image `system-images;android-33;default;x86_64`, bien plus lente. Sans
  accélération, ses pages plantent dès l'ouverture, sauf après
  `adb shell "echo '_ --js-flags=--no-verify-snapshot-checksum' > /data/local/tmp/webview-command-line"`.
- Mets un `timeout` devant chaque commande `adb` : elle attend indéfiniment si l'émulateur s'est arrêté.

Ce qu'il ne dit pas : la vitesse (il est bien plus lent que le cadre, surtout en 3D), le Wi-Fi, et les particularités du
fabricant.
Il a aussi plus de mémoire, environ 1,5 Go : compare l'appli à elle-même avec `node tools/cadre.mjs memoire`.
