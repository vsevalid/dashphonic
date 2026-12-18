# Dashphonic

Player Bluetooth și ceas pentru unități auto FYT cu Android. Cu Dashphonic alături de navigație, puteți vedea titlul piesei și controla muzica de pe telefon.

[English](README.md) · [Русский](README.ru.md) · [Українська](README.uk.md)

<p align="center"><img src="docs/media/dashphonic-demo.gif" width="320" alt="Dashphonic: schimbarea pieselor, versuri sincronizate și ecranul călătoriei"></p>

## De ce există

Pe firmware-ul FYT, playerul Bluetooth rulează în serviciul de sistem `com.syu.ms` și nu creează o sesiune media Android. De aceea widgeturile obișnuite nu văd muzica redată de pe telefon. Dashphonic folosește interfața AIDL (`com.syu.ipc.IRemoteToolkit`) și primește direct titlul, artistul, poziția și volumul piesei.

## Funcții

- Titlul, artistul și progresul piesei, cu pauză și schimbarea pieselor
- Android MediaSession pentru widgeturi compatibile, cu metadate, copertă, progres și comenzi de redare
- Gesturi pentru schimbarea pieselor, pauză și volum
- Coperți prin iTunes Search și MusicBrainz, versuri sincronizate prin LRCLIB
- Conectarea telefonului prin Bluetooth, căutarea dispozitivelor și nume personalizate
- Ceas, dată, temperatură, bateria telefonului și graficul tensiunii mașinii
- Temă luminoasă și întunecată, modul Zen, fonturi și limbile rusă, engleză, ucraineană și română
- Actualizări prin GitHub Releases

## Dispozitive compatibile

Aplicația a fost construită și testată pe Ekiy T7 cu FYT UIS7862 și Android 10. Alte unități FYT cu UIS7862 sau UIS8581 și serviciul `com.syu.ms` ar trebui să funcționeze, însă compatibilitatea depinde de firmware.

Aveți nevoie de Android 9 sau o versiune mai recentă. ID-ul aplicației este `com.ava.car`. Firmware-ul FYT trimite mesajele media doar către pachetele din lista aprobată, iar acest ID se află în listă. Dashphonic nu poate fi instalat împreună cu o altă aplicație care folosește `com.ava.car`.

## Instalare

1. Descărcați `dashphonic-X.Y.Z.apk` de pe pagina [Releases](https://github.com/vsevalid/dashphonic/releases/latest).
2. Deschideți APK-ul pe unitate și permiteți instalarea din sursa respectivă.
3. Porniți Dashphonic separat sau în modul ecran împărțit.
4. Selectați Bluetooth pe unitatea auto și porniți muzica de pe telefon.

## Widgeturi și limbă

Reveniți la ecranul principal. Dacă widgetul vă cere să alegeți un player, selectați **Dashphonic**. Într-un widget compatibil și în notificarea Android puteți vedea detaliile piesei și coperta, opri temporar sau relua redarea și schimba piesa. Bara de progres arată poziția curentă. Pentru a sări la un anumit moment din piesă, folosiți telefonul.

Serviciul rulează în fundal în timpul redării prin Bluetooth. Când schimbați sursa audio, deconectați telefonul sau opriți contactul, Dashphonic încheie sesiunea media și elimină notificarea. Aplicațiile cu acces la sesiunile media Android pot citi datele piesei curente.

Atingeți ceasul și alegeți **Setări → Limbă**. Fiecare atingere schimbă limba. Dacă interfața este în rusă, apăsați pe **Язык** și apoi pe opțiunea corespunzătoare în fiecare limbă până apare **Română**.

## Date și rețea

Dashphonic nu are conturi, analiză de utilizare sau reclame. Setările, istoricul tensiunii și memoria cache pentru coperți și versuri rămân pe unitate.

Aplicația folosește rețeaua numai pentru coperți, versuri, meteo și actualizări. Permisiunea de locație este cerută doar când alegeți meteo după locația curentă.

## Construire

Aveți nevoie de JDK 17, Android SDK API 34 și Gradle 8.2.1.

```bash
gradle :app:assembleDebug
node --test tests/*.test.cjs
```

## Licență

MIT. Fonturile sunt distribuite sub SIL Open Font License, iar fișierele licențelor se află lângă ele în `app/src/main/assets/fonts`.
