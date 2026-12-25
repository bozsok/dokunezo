# DokuNéző – Saját Android Dokumentumnézegető

Egyszerű, reklámmentes, teljesen offline, kizárólag olvasásra (megtekintésre) szolgáló Android-alkalmazás Microsoft Office- és PDF-dokumentumokhoz.

## Támogatott formátumok
- **Szöveges dokumentumok**: `.doc`, `.docx`
- **Táblázatok**: `.xls`, `.xlsx` (felső munkalapválasztó chippel)
- **Prezentációk**: `.ppt`, `.pptx` (az eredetihez közeli diamegjelenítés, animációk nélkül, lebegő diaváltóval)
- **PDF-dokumentumok**: `.pdf` (beépített Android `PdfRenderer`)

## Főbb jellemzők
- **Csak olvasó (viewer) kialakítás**: Nincs szerkesztőfelület, nincsenek felesleges menük vagy eszköztárak.
- **100% offline**: Az alkalmazás nem kér internet-hozzáférést.
- **Magyar nyelvű DokuNéző felület**: Kézi nap/hold témaváltó a fejlécben (alapértelmezetten világos téma, a rendszerbeállítástól függetlenül).
- **Egyszerű fájlmegnyitás**:
  - Beépített, DokuNéző stílusú helyi fájlböngésző (lista- és rácsnézettel, közvetlenül a *Letöltések* mappában nyílva, *Dokumentumok* és *Belső tárhely* gyorsváltóval).
  - Tartalék Android rendszer-fájlválasztó (`ACTION_OPEN_DOCUMENT`), amely engedély nélkül is bármikor használható.
  - Legutóbbi fájlok lista formátumszűrővel (*Mind, PDF, DOCX, XLSX, PPTX*).
  - Közvetlen megnyitás a rendszer *„Megnyitás ezzel”* menüjével azokból a fájlkezelőkből és üzenetküldőkből, amelyek kompatibilis MIME-típussal és olvasási joggal adják át a fájlt.

## Architektúra röviden
- **Felhasználói felület**: Kotlin + AndroidX AppCompat XML nézetek (DokuNéző világos/sötét téma)
- **Office-megjelenítőmotor**: LibreOfficeKit (előre lefordított `arm64-v8a` natív motor és megjelenítőréteg)
- **PDF-megjelenítőmotor**: Android natív `android.graphics.pdf.PdfRenderer`
- **Fájlhozzáférés**: Közvetlen helyi fájlböngészés (saját használatra optimalizálva: `MANAGE_EXTERNAL_STORAGE` Android 11+-on, `READ_EXTERNAL_STORAGE` + `requestLegacyExternalStorage` Android 10-en) + Android Storage Access Framework (SAF) tartalék fájlválasztó és `ACTION_VIEW` fogadás

## Fejlesztői követelmények
- **Operációs rendszer**: Windows 10 / 11 (PowerShell)
- **JDK**: OpenJDK 17 (`JAVA_HOME` beállítva)
- **Android SDK**: API 35 (`platforms/android-35`, `build-tools/35.0.0`, `platform-tools`)
- **Célkészülék**: Android 10+ (API 29+), `arm64-v8a` architektúra (kézi APK-telepítéssel)

## Fordítás és telepítés
1. A projekt gyökerében lévő `local.properties` fájlban add meg az Android SDK útvonalát:
   ```properties
   sdk.dir=C\:\\Users\\<Felhasználónév>\\AppData\\Local\\Android\\Sdk
   ```
2. Debug vagy aláírt Release APK fordítása Windows PowerShellből:
   ```powershell
   .\gradlew.bat assembleDebug
   .\gradlew.bat assembleRelease
   ```
   *(Az aláírt Release APK-hoz helyi, verziókezelésből kizárt `keystore.properties` fájl és kulcstár szükséges.)*
3. Telepítés telefonra:
   - Másold át a kész `app\build\outputs\apk\release\app-release.apk` (vagy `debug\app-debug.apk`) fájlt a telefonodra.
   - Nyisd meg a telefon fájlkezelőjében, és telepítsd kézzel (szükség esetén engedélyezd az *„Ismeretlen alkalmazások telepítése”* opciót az adott fájlkezelőhöz).
   - *(Opcionális hibakeresés)*: Natív összeomlás (pl. `SIGSEGV`) vizsgálatához az Android SDK `platform-tools\adb.exe` eszköze (`adb logcat`) továbbra is rendelkezésre áll.

## Dokumentáció
- Változásnapló (kiadások): [CHANGELOG.md](CHANGELOG.md)
- Részletes projektkontextus: [project-context.md](project-context.md)
- Részletes megvalósítási terv: [IMPLEMENTATION_PLAN.md](IMPLEMENTATION_PLAN.md)

## Licenc és harmadik féltől származó komponensek
Az alkalmazás Office-megjelenítőmotorja a nyílt forráskódú **LibreOffice / LibreOfficeKit** komponenseire épül, amelyek a **Mozilla Public License 2.0 (MPL-2.0)** feltételei szerint használhatók fel. A felhasznált pontos verziószámot és a licencszöveget a projekt a `LICENSES/` mappában rögzíti.
