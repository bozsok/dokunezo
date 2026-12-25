# Változásnapló (Changelog)

A projekt minden lényeges változása ebben a fájlban kerül rögzítésre.
A verziószámozás a [Szemantikus Verziózás (SemVer)](https://semver.org/lang/hu/) elveit követi.

## [1.0.0] – 2026-12-24

Az első teljes értékű, aláírt, saját használatra készült **DokuNéző** Android-kiadás (`applicationId = "hu.sajat.docviewer"`, `versionCode = 1`, `arm64-v8a`, Android 10+ / API 29+).

### Hozzáadva
- **Teljesen offline, reklámmentes, csak olvasó (viewer) kialakítás**:
  - Az alkalmazás nem kér `INTERNET` jogosultságot, és szigorúan letiltja a szerkesztést (`ALLOW_EDITING = false`), a felesleges menüket, eszköztárakat és írási jogosultság-kéréseket.
- **Támogatott dokumentumformátumok és megjelenítőmotorok**:
  - **Word (`.doc`, `.docx`)**: Előre lefordított `arm64-v8a` LibreOfficeKit motor (`26.2.7.3`, MPL-2.0), gyári lapárnyék eltávolítva (`main.xcd`), többoldalas dokumentumoknál 0,5 mp után eltűnő lebegő oldalszámlálóval.
  - **Excel (`.xls`, `.xlsx`)**: LibreOfficeKit motor pontosított sor- és oszlopfejléc-skálázással (`.uno:SheetGeometryData`), üres képletsor elrejtésével és a felső sávban elhelyezett munkalapválasztó chippel.
  - **PowerPoint (`.ppt`, `.pptx`)**: LibreOfficeKit motor pontos, animáció nélküli diamegjelenítéssel, atomi csempefrissítéssel és koppintásra visszahozható, 0,5 mp után eltűnő lebegő alsó diaváltó jelvénnyel (`‹ X / Y ›`).
  - **PDF (`.pdf`)**: Beépített Android `PdfRenderer` API szálbiztos rendereléssel, bájtkorlátozott `LruCache` gyorsítótárral, kétujjas és dupla koppintásos nagyítással, adatfolyam-tartalékkal (stream fallback) és középpont-alapú, 0,5 mp után eltűnő oldalszámlálóval.
- **DokuNéző felhasználói felület (magyar nyelven)**:
  - Saját adaptív alkalmazásikon és letisztult Kotlin + AndroidX AppCompat XML nézetek.
  - Kézi nap/hold témaváltó a fejlécben (alapértelmezetten világos téma, a rendszerbeállítástól függetlenül, mentett beállítással).
  - Kezdőképernyő formátumszűrős (*Mind, PDF, DOCX, XLSX, PPTX*) legutóbbi fájlok listával (legfeljebb 12 tartósan elérhető elem, fájlméret, dátum, egyedi törlés és teljes ürítés jogosultság-elengedéssel).
  - Beépített, DokuNéző stílusú helyi fájlböngésző (lista- és rácsnézet, közvetlen *Letöltések* kezdőmappa, *Dokumentumok* és *Belső tárhely* gyorsváltó).
  - Tartalék Android rendszer-fájlválasztó (`ACTION_OPEN_DOCUMENT`) külön tárhelyengedély nélküli megnyitáshoz.
- **Egységes fájlmegnyitás és rendszerintegráció**:
  - Háromlépcsős `DocumentRouter` (MIME-típus → `DISPLAY_NAME` kiterjesztés → `%PDF-` / OOXML `[Content_Types].xml` / OLE2 bájtvizsgálat) háttérszálon.
  - Külső *„Megnyitás ezzel”* (`ACTION_VIEW`) belépési pont (`DocumentLaunchActivity`) mind a 7 formátumhoz.
  - Megnyitásonként egyedi ideiglenes gyorsítótár (`CacheFileBridge`) automatikus takarítással bezáráskor, dokumentumváltáskor és alkalmazásinduláskor.
- **Kiadási csomagolás**:
  - Aláírt Release APK (`signingConfigs.release`, saját kulcstárral, `useLegacyPackaging = true`, 16 KB-os `PT_LOAD` igazítású natív könyvtárakkal).

### Javítva
- **Office dokumentummegnyitás és viewport-kezelés**: Közvetlen, animáció nélküli kezdeti képernyőre igazítás (`setDocumentViewport`) éles csemperendereléssel és akadásmentes görgetéssel (`LOKitThread`, `GeckoLayerClient`, `ComposedTileLayer`, `JavaPanZoomController`).
- **OpenGL háttér és felébredés utáni megjelenítés**: Alkalmazásváltás és kijelzőfeloldás utáni fekete háttér/keret megszüntetése (`glClearColor` + `GL_BLEND`, `LayerView` `REFRESH`).
- **Munkamenet- és fájlbiztonság**: Aszinkron, `try-with-resources` alapú Office-fájlmásolás, sorosított előzménykezelés, tiszta munkamenetváltás (`singleTask` + aszinkron lezárás), valamint sérült, üres, jelszóvédett és nem elérhető fájlok összeomlásmentes, magyar nyelvű hibakezelése.
