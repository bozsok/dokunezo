# Részletes megvalósítási terv – Saját Android Dokumentumnézegető

Ez a dokumentum a teljesen offline, reklámmentes, kizárólag olvasásra szolgáló Android-alkalmazás (`doc`, `docx`, `xls`, `xlsx`, `ppt`, `pptx`, `pdf`) teljes mérnöki megvalósítási terve.

---

## 1. Rendszerarchitektúra és modulok

```mermaid
flowchart TD
    A["Fájlmegnyitás (SAF / Megnyitás ezzel Intent)"] --> B["DocumentRouter (MIME + kiterjesztés + fejléc ellenőrzés)"]
    B -->|".pdf"| C["PdfViewerActivity (Android PdfRenderer + LruCache)"]
    B -->|".doc, .docx, .xls, .xlsx, .ppt, .pptx"| D["CacheFileBridge (content:// -> belső cacheDir másolás)"]
    D --> E["LibreOfficeMainActivity (AppCompat XML keret + felső munkalapválasztó / lebegő diaváltó)"]
    E --> F["LibreOfficeKit megjelenítőréteg (Bootstrap + csempézett renderelő)"]
    F --> G["Natív LibreOfficeKit motor (arm64-v8a .so + assets)"]
```

### Tervezett mappaszerkezet
```text
d:\dev\Android viewers\
├── app\
│   ├── build.gradle.kts
│   └── src\main\
│       ├── AndroidManifest.xml
│       ├── assets\                     # LibreOfficeKit futásidejű erőforrások (program, share, unpack)
│       ├── jniLibs\arm64-v8a\          # Előre fordított LibreOfficeKit natív .so könyvtárak
│       ├── java\
│       │   ├── org\libreoffice\...     # A kiválasztott kiadásból átvett Bootstrap/JNI és megjelenítőréteg
│       │   └── hu\sajat\docviewer\     # Saját, tiszta Kotlin + AppCompat XML alkalmazáskód
│       │       ├── data\
│       │       │   ├── RecentFilesRepository.kt
│       │       │   ├── SavedFoldersRepository.kt
│       │       │   ├── ThemePreferences.kt
│       │       │   └── CacheFileBridge.kt
│       │       ├── domain\
│       │       │   ├── DocumentType.kt
│       │       │   └── DocumentRouter.kt
│       │       └── ui\
│       │           ├── DocumentLaunchActivity.kt  # Egységes külső „Megnyitás ezzel”
│       │           ├── browser\                   # Beépített helyi fájlböngésző (lista/rács)
│       │           ├── home\                      # DokuNéző kezdőképernyő + legutóbbi fájlok
│       │           └── pdf\                       # PdfRenderer alapú nézegető
│       └── res\
│           └── layout\                 # AppCompat XML felületek (kézi világos/sötét téma)
├── LICENSES\                           # MPL-2.0 és felhasznált LibreOffice-verzió azonosítója
├── gradle\
├── build.gradle.kts
├── settings.gradle.kts
├── local.properties                    # Helyi Android SDK útvonal (nem verziókezelendő)
├── CHANGELOG.md                        # Verziókövetett változásnapló (1.0.0)
├── project-context.md
├── README.md
└── IMPLEMENTATION_PLAN.md
```

---

## 2. 0. fázis – Környezet és kiindulási komponensek előkészítése

### 2.1. Fejlesztői környezet rögzítése
- **JDK**: Microsoft OpenJDK 17 (`C:\Program Files\Microsoft\jdk-17.0.21.103-hotspot\`).
- **Android SDK**: `%LOCALAPPDATA%\Android\Sdk` (`platforms/android-35`, `build-tools/35.0.0`, `platform-tools/adb.exe`).
- `local.properties` létrehozása a pontos `sdk.dir` útvonallal.
- Gradle Wrapper (Gradle 8.10+, Android Gradle Plugin 8.7+, Kotlin 2.0+) inicializálása.
- Célkészülék ellenőrzése: a telefon Android 10+ (API 29+) és `arm64-v8a` architektúrájú; az elkészült APK-k átmásolással és kézi telepítéssel kerülnek fel rá.

### 2.2. Kiindulási LibreOffice Viewer kiadás kiválasztása és elemzése
1. Konkrét kiadásjelölt letöltése: **F-Droid LibreOffice Viewer `26.2.7.3`**, ARM64 (`arm64-v8a`), `versionCode 135`. Az F-Droid buildreceptje a `libreoffice-26.2.7.3` forrástaget és a `StrippedUIEditing` buildváltozatot használja.
2. A `LICENSES/LIBREOFFICE_VERSION.txt` fájlban együtt rögzítjük az APK letöltési forrását, a SHA-256 ellenőrzőösszegét, a `versionCode`-ot és a pontos forrásverziót/taget (`libreoffice-26.2.7.3`).
3. Az APK kicsomagolása (ZIP-ként) egy ideiglenes elemzőmappába, és a teljes szükséges Android-modul leltározása:
   - `lib/arm64-v8a/*.so` – az összes natív függőség (`liblo-native-code.so`, `libc++_shared.so` stb.) és azok 16 KB-os lapméret-igazításának ellenőrzése.
   - `assets/` – a futásidejű fájlok (`unpack/`, `program/`, `share/`, `fundamentalrc`, `unorc`, betűkészletek) és az eredeti APK tömörítési beállításai (`noCompress`).
   - Az adott kiadás Android-moduljából (`libreoffice-26.2.7.3`, `StrippedUIEditing`) a teljes szükséges megjelenítőréteg átvétele: `android/Bootstrap` és `android/source` Java-osztályok, a hozzájuk tartozó `res/` erőforrások, manifestbejegyzések és buildbeállítások, hogy a JNI-függvényszignatúrák és erőforrás-hivatkozások 100%-osan egyezzenek a `.so` könyvtárakkal.

---

## 3. 1. mérföldkő – Futásidejű próba (Proof of Concept) [KRITIKUS KAPU]

> **Cél**: A lehető legkisebb kóddal, valódi telefonon bizonyítani, hogy a kiválasztott LibreOfficeKit natív motor a hozzá tartozó erőforrásokkal és megjelenítőréteggel együtt hibátlanul elindul a **saját csomagazonosítójú** (`hu.sajat.docviewer`) APK-ban.

### 3.1. Minimális Gradle-projekt és manifest-beállítások
- `applicationId = "hu.sajat.docviewer"`
- **Gradle `namespace`**: A prototípusban az átvett modul eredeti névterét (`namespace = "org.libreoffice"`) megtartjuk, így a meglévő `R`- és `BuildConfig`-hivatkozások módosítás nélkül helyben maradhatnak (a saját `applicationId` ettől függetlenül külön beállítható az Android Gradle Pluginben).
- **Csak olvasó buildjelző**: `buildConfigField("boolean", "ALLOW_EDITING", "false")` (a `strippedUI` változatnak megfelelően; a referencia F-Droid `StrippedUIEditing` APK-ban ez `true`).
- **SDK-verziók**: `minSdk = 29`, `targetSdk = 35`, `compileSdk = 35`. Mivel a referencia APK API 36-tal készült, az átvett Java-forrás és erőforrások API 35-ön való fordíthatóságát az első Gradle-build igazolja.
- **UNO fordítási függőség**: `compileOnly` függőségként az `org.libreoffice:libreoffice` csomag (a `LOKitTileProvider.java` 6 `com.sun.star.awt.Key` fordításidejű konstansához; `java_uno.jar` és `unoloader.jar` nem szükséges — az első Gradle-fordítás igazolja).
- ABI-szűrés: `ndk { abiFilters += "arm64-v8a" }`
- **Natív csomagolás (AGP 8.7+)**: Az ellenőrzött F-Droid APK (`extractNativeLibs=true`, tömörített `.so` fájlok) alapján a `packaging { jniLibs { useLegacyPackaging = true } }` opciót állítjuk be. Mind a 14 `.so` könyvtár igazoltan `0x4000` (16 KB) `PT_LOAD` igazítású.
- **Tömörítési kivételek (`noCompress`)**: Az ellenőrzött F-Droid APK-ban a LibreOffice-assetek (`program/`, `share/`, `unpack/`) tömörítettek, külön `noCompress` kivétel nem szükséges hozzájuk.
- `INTERNET` jogosultság szándékos elhagyása.

### 3.2. Natív motor inicializálási láncának bekötése
1. A `jniLibs/arm64-v8a/`, `assets/` (a `fonts.conf` fájlban az `org.documentfoundation.libreoffice` csomagazonosító cseréjével `hu.sajat.docviewer`-re), valamint az adott kiadásból átvett `res/` erőforrások és manifestbejegyzések beemelése.
2. A verzióazonos `org.libreoffice.kit.*` és Bootstrap/megjelenítő Java-osztályok beemelése (a JNI csomagnevek megőrzésével! A natív `.so` fájlok a `Java_org_libreoffice_kit_...` szimbólumneveket várják, ezért ezeket az osztályokat **tilos átnevezni** vagy másik csomagba áthelyezni).
3. A saját `applicationId` kompatibilitásának ellenőrzése a `Bootstrap` kódban: a 26.2.7.3 kiadás indítókódja eredetileg az `applicationInfo.dataDir` mellett a gyorsítótár útvonalát (`cacheDir`), az `AssetManager` példányt és a `getPackageResourcePath()` értékét adja át a natív motornak. Az első próbában **megtartjuk a kiadás eredeti útvonalkezelését**, és kizárólag a ténylegesen beégetett `org.documentfoundation.libreoffice` csomagazonosítókat módosítjuk, ha találunk ilyeneket.
4. Minimális teszt-Activity készítése: egyetlen gomb, amely megnyitja a rendszer fájlválasztóját, átmásolja a fájlt a `cacheDir`-be (`CacheFileBridge`), majd átadja a LibreOfficeKit megjelenítőrétegnek, és tartalmaz egy alapvető munkalapváltó tesztvezérlőt is (a meglévő `LOKitThread` eseménykezelésén keresztül).
5. **Hibakeresés (kézi telepítés + ADB tartalék)**:
   - A PoC-verzió tartalmaz egy egyszerű, képernyőn megjeleníthető és másolható naplót a kezelhető kivételekhez (pl. `UnsatisfiedLinkError`, Java/Kotlin indítási hibák).
   - Mivel egy natív `SIGSEGV` azonnal leállíthatja a folyamatot a képernyős kiírás előtt, a kézi APK-telepítés mellett **megtartjuk az ADB-s (`adb logcat`) hibakeresés lehetőségét** is.

### 3.3. Futásidejű ellenőrzés és elfogadási kritériumok (Go / No-Go kapu)
A Debug APK (`app\build\outputs\apk\debug\app-debug.apk`) átmásolása a telefonra, kézi telepítése és két külön szempont szerinti vizsgálata:
1. **Referencia-ellenőrzés (képminőség mérése)**: Először ugyanazokat a tesztfájlokat (tabulátoros/felsorolásjeles `.doc`/`.docx`, diagramos és több munkalapos `.xls`/`.xlsx`, áttetsző kitöltésű/túlméretezett képes `.ppt`/`.pptx`) ugyanazon a telefonon a kiválasztott **F-Droid 26.2.7.3** kiadással nyitjuk meg.
2. **Integrációs teszt (saját APK összevetése a referenciával)**:
   - **Indulás**: A saját `hu.sajat.docviewer` APK-ban nincs `UnsatisfiedLinkError`, nincs `SIGSEGV`, az erőforrások kicsomagolása hibamentesen lefut.
   - **Egyező képminőség**: A saját APK ugyanazt a megjelenítési minőséget hozza mindegyik tesztfájlon, mint a referencia F-Droid 26.2.7.3 kiadás.
   - **Munkalapváltás**: Legalább egy több munkalapos `.xls`/`.xlsx` fájlon a munkalapváltás (`LOKitThread` eseménykezelésével, a látható terület és a csempék újrarenderelésével) hibamentesen működik.
   - **Nagyítás és görgetés**: A csempézett renderelő simán, összeomlás nélkül reagál.

*Döntési kapu*:
- Ha az integráció és a képminőség is rendben van → tovább a 2. mérföldkőre.
- Ha a saját APK-ban integrációs hiba van (amely az F-Droid-kiadásban nem jelentkezik) és a Java/Bootstrap rétegből nem oldható meg → tartalék „B” út (WSL2/Linux célzott `LibreOffice/core` build).
- Ha egy megjelenítési hiba már magában az F-Droid 26.2.7.3 kiadásban is fennáll → azt a változatlan motor saját fordítása nem javítja ki; ilyenkor újabb LibreOffice-kiadás vagy elfogadási kompromisszum mérlegelése szükséges.

---

## 4. 2. mérföldkő – PDF-motor (`PdfRenderer`) és `DocumentRouter`

### 4.1. Biztonságos dokumentum-útválasztó (`DocumentRouter`)
- Támogatott típusok enumként: `DOC`, `DOCX`, `XLS`, `XLSX`, `PPT`, `PPTX`, `PDF`.
- **Háromlépcsős típusfelismerés** (*Best Practice*):
  1. `ContentResolver.getType(uri)` (MIME-típus).
  2. `OpenableColumns.DISPLAY_NAME` lekérdezése és fájlkiterjesztés vizsgálata (sok e-mail-kliens vagy fájlkezelő `application/octet-stream` MIME-típust ad át).
  3. **Konténer- és tartalomvizsgálat** végső biztosítékként:
     - `%PDF-` fejléc → PDF.
     - `50 4B 03 04` (ZIP konténer) → a belső mappák (`word/`, `xl/`, `ppt/`) a dokumentumcsaládra utalnak; a pontos OOXML-típust a csomag tartalomtípusaival (`[Content_Types].xml`) együtt határozzuk meg (`.docx` / `.xlsx` / `.pptx`).
     - `D0 CF 11 E0 A1 B1 1A E1` (OLE2 konténer) → a konténerfejléc önmagában nem dönti el a típust, ezért a belső OLE2-folyamok (`WordDocument`, `Workbook`/`Book`, `PowerPoint Document`) és/vagy a fájlkiterjesztés alapján történik a pontos besorolás.

### 4.2. Ideiglenes fájlmásoló híd (`CacheFileBridge`)
- A szolgáltatótól kapott `DISPLAY_NAME` csak kijelzésre alkalmas. A gyorsítótárban (`context.cacheDir/opened_docs/`) **megnyitásonként egyedi alkönyvtár vagy egyedi fájlnév (pl. UUID + normalizált eredeti kiterjesztés)** készül, hogy két azonos nevű dokumentum soha ne ütközzön és ne írja felül egymást.
- **Automatikus takarítás**:
  - Dokumentum bezárásakor törli az adott megnyitáshoz tartozó ideiglenes fájlt/alkönyvtárat.
  - Az alkalmazás indulásakor töröl minden korábbi, ott maradt (pl. váratlan bezárás utáni) ideiglenes fájlt, hogy soha ne hízson fel a tárhely.

### 4.3. Natív PDF-megjelenítő (`PdfViewerScreen`)
- **Motor**: `android.graphics.pdf.PdfRenderer`. Mivel a `PdfRenderer` közvetlen megnyitáshoz **pozicionálható (seekable) `ParcelFileDescriptor`** szükséges, ha a fájlszolgáltató csak adatfolyamot (pipe/stream) ad, automatikusan a `CacheFileBridge` által készített helyi másolatból nyitja meg a dokumentumot.
- **Szálbiztonság**: Egyetlen `Mutex` védi a `PdfRenderer.Page` megnyitását, renderelését és bezárását háttérszálon (`Dispatchers.IO`).
- **Memóriakezelés**: Bájtban rögzített felső korlátú `LruCache<PageKey, Bitmap>` (a készülék memóriájához igazított fix bájtkorlát, pl. legfeljebb 32–64 MiB), és a nagyított oldalak renderelési bitmap-mérete is szigorúan ehhez a bájtkorláthoz igazodik (vagy látható részlet / csempe szerint korlátozott), az OOM elkerülésére.
- **Interakció**:
  - Függőleges görgetés (`LazyColumn`).
  - Pinch-to-zoom (1x – 4x) és dupla koppintásos nagyítás/visszaállítás.
  - Nagyítás befejezésekor az aktuálisan látható oldal magasabb felbontású újrarajzolása a memóriakereten belül, hogy a szöveg borotvaéles maradjon.
  - Letisztult, halvány oldalszámláló jelvény (pl. `3 / 18`), amely görgetés után pár másodperccel elhalványul.

---

## 5. 3. mérföldkő – Faék egyszerűségű, csak olvasó UI (Kotlin + AppCompat XML)

### 5.1. Téma, nyelvezet és szigorú olvasási mód
- **AndroidX AppCompat DayNight** alapú **DokuNéző** téma kézi nap/hold témaváltóval (alapértelmezetten világos téma, a rendszerbeállítástól függetlenül, `SharedPreferences`-ben mentve; felesleges Compose/DataStore függőségek nélkül).
- Kizárólag magyar nyelvű feliratok. A kiadási (Release) változatban a felhasználói hibaüzenetek kizárólag magyar nyelvűek (a diagnosztikai PoC/Debug változat nyers, másolható hibanaplója ettől függetlenül megmaradhat hibakereséshez).
- **Tesztelhető csak olvasási mód**: Nemcsak a szerkesztőgombok rejtettek, hanem cellára vagy szövegre koppintva sem lehet szerkesztésbe lépni (kurzor/billentyűzet nem aktiválódik), és az alkalmazás nem kér írási jogot az eredeti fájlhoz.

### 5.2. Kezdőképernyő (`HomeActivity`) és helyi fájlböngésző (`FolderBrowserActivity`)
- Felső sáv: Saját **DokuNéző** ikon, alkalmazásnév és kézi nap/hold témaváltó.
- Központi gomb: **„Fájl megnyitása”** (beépített, DokuNéző stílusú helyi fájlböngésző lista- és rácsnézettel, közvetlenül a *Letöltések* mappában nyílva, *Dokumentumok* és *Belső tárhely* gyorsváltóval) + tartalék **„Rendszer fájlválasztó”** (`ACTION_OPEN_DOCUMENT`), amely külön tárhelyengedély nélkül is bármikor használható. A típusfelismerés háttérszálon fut, hogy lassú fájlszolgáltatónál se akadjon meg a felület.
- **Legutóbbi fájlok** lista (maximum 12 elem, `SharedPreferences`-ben JSON-ként tárolva, formátumszűrő chipekkel: *Mind, PDF, DOCX, XLSX, PPTX*):
  - Fájl neve, típusjelvény (`PDF` / `DOC` / `XLS` / `PPT`), fájlméret, magyar dátum, `⋮` műveleti menü.
  - **Csak tartósan újranyitható elemek kerülnek a listába**: `contentResolver.takePersistableUriPermission(..., FLAG_GRANT_READ_URI_PERMISSION)` sikeres megszerzése vagy helyi `file://` útvonal esetén mentjük a bejegyzést; a kívülről (pl. e-mailből) érkező, csak ideiglenes olvasási jogú URI-k nem kerülnek bele az előzményekbe.
  - **Jogosultság elengedése**: Egyedi törléskor, a teljes lista ürítésekor és a 12 elemes korlát miatti kieséskor az alkalmazás elengedi (`releasePersistableUriPermission`) a kikerülő fájlok tartós olvasási jogát.
  - Ha egy korábban mentett fájl később törlődött vagy elveszett a hozzáférése, érthető magyar üzenet jelenik meg, és automatikusan eltávolításra kerül a listából.
  - Egyetlen **„Ürítés”** gomb a teljes lista törlésére.

### 5.3. Excel munkalapválasztó
- A dokumentum betöltése után a munkalapok listája a LibreOfficeKit / Viewer meglévő **`LOKitThread` eseménykezelésén** keresztül érkezik meg a felületre.
- Ha a dokumentum táblázat (`.xls`, `.xlsx`) és egynél több munkalapja van, a felső sávban megjelenik egy munkalapválasztó chip (pl. `Munka1 ▾`), amellyel az álló és fekvő nézet hasznos magassága nem csökken.
- Munkalap kiválasztásakor a váltási esemény a **`LOKitThread`** sorába kerül (`LOKitShell.sendChangePartEvent`), amely elvégzi a munkalapváltást, a látható terület frissítését és a megjelenített csempék újrarajzolását.
- Minden egyéb LibreOffice Viewer oldalsó fiók, üres képletsor, szerkesztőgomb és menü eltávolítva.

### 5.4. PowerPoint diaváltó
- `.ppt` / `.pptx` esetén lebegő kék alsó diaváltó jelvény (`‹ X / Y ›`), amely 0,5 másodperc után automatikusan eltűnik, a diára koppintva pedig bármikor visszahozható.

### 5.5. Rendszerintegráció („Megnyitás ezzel”)
- `AndroidManifest.xml` intent-szűrők az `ACTION_VIEW` műveletre (`DEFAULT` és `BROWSABLE` kategória) a `content` és `file` sémákra az alábbi MIME-típusokkal:
  - `application/pdf`
  - `application/msword`
  - `application/vnd.openxmlformats-officedocument.wordprocessingml.document`
  - `application/vnd.ms-excel`
  - `application/vnd.openxmlformats-officedocument.spreadsheetml.sheet`
  - `application/vnd.ms-powerpoint`
  - `application/vnd.openxmlformats-officedocument.presentationml.presentation`
- Új intent érkezésekor a PDF-nézet (`PdfViewerActivity`) `singleTop` + `onNewIntent` módban, az Office-nézet (`LibreOfficeMainActivity`) pedig `singleTask` + `onNewIntent` → `recreate()` módban tisztán lezárja az aktuális dokumentumot és ideiglenes másolatát, majd megnyitja az új fájlt.

---

## 6. 4. mérföldkő – Hibakezelés, optimalizálás és kiadás

### 6.1. Átfogó hibakezelés (magyar üzenetekkel)
- **Jelszóval védett fájl**: Felismerés és érthető jelzés („Ez a dokumentum jelszóval védett, jelenleg nem nyitható meg.”).
- **Sérült vagy üres fájl**: Összeomlás helyett barátságos hibaoldal „Vissza” gombbal.
- **Felhőből nem elérhető fájl** (pl. Google Drive offline állapotban): `IOException` elkapása és egyértelmű tájékoztatás („A fájl jelenleg nem érhető el a készüléken.”).
- **Kevés memória**: `onTrimMemory` figyelése, PDF bitmap-gyorsítótár ürítése.

### 6.2. Teljesítmény és tárhely
- Az `1.0.0` kiadási buildben az R8 kódcsökkentés szándékosan kikapcsolva maradt (`isMinifyEnabled = false`), hogy a JNI-hívások és az aláírt kiadási build stabilitása biztosított legyen (későbbi kiadásban opcionálisan bekapcsolható szigorú `-keep class org.libreoffice.** { *; }` szabályokkal).
- Csak `arm64-v8a` csomagolása, így a telepítő mérete ~88 MiB körül tartható.

### 6.3. Aláírt Release APK és végleges tesztlista (`1.0.0` – elkészült)
- Saját aláíró kulcstár (`dokunezo-release.jks`) és `keystore.properties` létrehozva (mindkettő kizárva a verziókezelésből a `.gitignore` fájlban), bekötve a `signingConfigs.release` konfigurációba (`app/build.gradle.kts`).
- **Végleges elfogadási tesztlista valós telefonon (`1.0.0` kiadás)**:
  - [x] Repülőgép üzemmódban minden alábbi teszt hibamentesen fut.
  - [x] **Csak olvasási mód**: szövegre vagy Excel-cellára koppintva nem nyílik meg szerkesztés/billentyűzet, az app nem kér írási jogot az eredeti fájlhoz.
  - [x] `.doc` és `.docx` (felsorolásjelek, pontozott tabulátorvonalak, képek, táblázatok, **laphatárok nagyítva is** — gyári lapárnyék nélkül, animáció nélküli éles megnyitás) – helyes megjelenítés.
  - [x] `.xls` és `.xlsx` (oszlopszélességek, diagramok, pontos sor-/oszlopfejlécek, több munkalap közötti váltás a **felső munkalapválasztó chippel**) – helyes megjelenítés.
  - [x] `.ppt` és `.pptx` (áttetsző kitöltés, túlméretezett kép helyes levágása, korábban animációval ellátott képek az álló dián is látszanak, sima diaváltás, **diajelvény visszahozása koppintásra** és 0,5 mp-es eltűnés) – helyes megjelenítés.
  - [x] `.pdf` (nagyítás, éles szöveg, többoldalas görgetés, pontos oldalszám-váltás és 0,5 mp-es eltűnés) – helyes megjelenítés.
  - [x] Belső fájlböngésző (lista- és rácsnézet, *Letöltések*), tartalék rendszer-fájlválasztó és külső *„Megnyitás ezzel”* működik.
  - [x] Kézi nap/hold témaváltó (alapból világos, világos/sötét váltás minden képernyőn) megfelelően működik.
  - [x] Sérült, üres, jelszóvédett és törölt/nem elérhető fájlok kezelése összeomlás nélkül, magyar üzenettel.
  - [x] Dokumentumváltás és bezárás után az ideiglenes gyorsítótár üres marad.

---

## 7. Kockázatok és enyhítési terv

| Kockázat | Valószínűség | Hatás | Enyhítési terv |
| :--- | :--- | :--- | :--- |
| Az előre fordított `.so` fájlok és a Git-forrásból átvett Java-osztályok JNI-verziója eltér | Közepes | Magas | Pontosan az APK verziószámához/commitjához tartozó Java-forrás használata, ellenőrzés az 1. mérföldkőben. |
| A `Bootstrap` kód beégetett csomagnevet (`org.documentfoundation.libreoffice`) keres | Közepes | Közepes | A `LibreOfficeKit.java` és `Bootstrap` osztályok átvizsgálása, a kiadás eredeti útvonalkezelésének megtartása és a ténylegesen beégetett csomagazonosítók cseréje dinamikus `context.packageName` értékre. |
| R8/ProGuard összetöri a JNI-hívásokat Release buildben | Magas | Magas | Kötelező `-keep class org.libreoffice.** { *; }` szabály és Release APK külön tesztelése telefonon. |
| Az „A” út technikai akadályba ütközik az 1. mérföldkőben | Alacsony–közepes | Magas | Előre megtervezett tartalék „B” út (WSL2/Linux build), mielőtt bármilyen UI-munkát elvégeznénk. |
