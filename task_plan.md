# Plan: SourceGrabber — lấy toàn bộ mã nguồn từ link (Build)
Repo map: Android Kotlin + Jetpack Compose (material3), 1 module `:app`, minSdk 24, HttpURLConnection + Gson, không Room/OkHttp (nhẹ). Core thuần JVM trong `core/` (test được bằng JUnit), UI Compose trong `ui/`.
Contract: `app/src/main/java/com/sourcegrabber/app/core/Models.kt` (frozen v0 — SourceRef/FileEntry/Snapshot/HttpTransport)
Check: `./gradlew testDebugUnitTest assembleDebug` (GitHub Actions, artifact APK)
## Tasks
- T1 | owner: main | files: gradle/manifest/res/MainActivity+ui/ | depends: - | accept: CI green | status: doing | tries: 0
- T2 | owner: sub | files: core/UrlParser.kt, core/TextUtils.kt, test/UrlParserTest.kt, test/TextUtilsTest.kt | depends: T1-contract | accept: unit tests pass CI | status: done | tries: 0
- T3 | owner: sub | files: core/HttpTransport.kt, core/GitHubClient.kt, test/GitHubClientTest.kt | depends: T1-contract | accept: unit tests pass CI | status: done | tries: 0
- T4 | owner: sub | files: core/WebClient.kt, core/ZipClient.kt, test/WebAndZipTest.kt | depends: T1-contract | accept: unit tests pass CI | status: done | tries: 0
- T5 | owner: main | files: core/SourceLoader.kt, ui/*, HistoryStore, Exporter | depends: T2,T3,T4 | accept: CI green + APK | status: done | tries: 0
- T6 | owner: sub(reader) | audit bảo mật/hiệu năng diff cuối | depends: T5 | accept: báo cáo lỗi thật | status: done | tries: 0
Kết quả: CI xanh (run 49249282252, job build 1m05s), 45 unit tests pass, APK debug trong artifacts của run + `SourceGrabber-debug.apk` ở Desktop. Audit findings HIGH/MED đã sửa (slash-branch, redirect thủ công, ZIP cache/dedupe, cảnh báo ZIP thiếu tệp, preview trên IO, history redaction, cleartext cho link user dán, MediaStore pending).
Critical path: T1 -> (T2,T3,T4 song song) -> T5 -> CI/APK
Tính năng: dán link (GitHub repo/tree/blob, raw, web, .zip) -> cây tệp + thống kê -> xem code (số dòng, highlight, tìm trong file, wrap, copy/share) -> tải ZIP toàn bộ (Downloads/share) -> lịch sử. Giới hạn: file 64MB/lượt tải, ZIP 100MB, GitHub API không token 60 req/h (có ô token tuỳ chọn).
