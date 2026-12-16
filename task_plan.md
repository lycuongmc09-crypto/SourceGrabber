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

# Plan Round 2: hoàn thiện + bổ sung (Feature/Polish, turbo 20 agents)
Contract v1: `core/Models.kt` frozen — không đổi. Facade `core/SourceLoader.kt` giữ nguyên API.
Check: CI `./gradlew testDebugUnitTest assembleDebug` + job release R8.
## Wave 1 (12 agents, file ownership rời nhau) — done, commit 4157056
- R2-T1 | A1 | files: MainActivity.kt, AndroidManifest.xml, res/xml/shortcuts.xml | share-intent + launcher shortcuts + initial_url | status: doing
- R2-T2 | A2 | files: core/SourceSearch.kt, test/SourceSearchTest.kt | tìm nội dung toàn snapshot (coroutine, giới hạn 2MB/tệp) | status: doing
- R2-T3 | A3 | files: core/GitHubMeta.kt, test/GitHubMetaTest.kt | metadata repo (stars/description/license) | status: doing
- R2-T4 | A4 | files: ui/BrowserScreen.kt | sort + lọc ngôn ngữ + chỉ văn bản + card README | status: doing
- R2-T5 | A5 | files: ui/ViewerScreen.kt | nhảy tới dòng + dialog thông tin tệp/mở raw | status: doing
- R2-T6 | A6 | files: ui/HomeScreen.kt | antislop: bỏ 3 feature card trùng, empty history thật, nhịp spacing | status: doing
- R2-T7 | A7 | files: ui/Theme.kt, ui/Highlight.kt, ui/Components.kt | typography/shapes/dark palette + CodePalette + components | status: doing
- R2-T8 | A8 | files: data/SessionCodec.kt, data/SessionStore.kt, test/SessionCodecTest.kt | lưu/khôi phục phiên cuối | status: doing
- R2-T9 | A9 | files: data/SecureTokenStore.kt, data/PrefsStore.kt | mã hoá token bằng Android Keystore | status: doing
- R2-T10 | A10 | files: util/Exporter.kt | manifest.json + onFile + cancel | status: doing
- R2-R1 | reader | audit antislop-ui 5 file UI | status: doing
- R2-R2 | reader | audit runtime Android/lifecycle/FileProvider | status: doing
## Wave 2 — done (chưa commit)
- R2-T11 search UI + MainActivity routing + Viewer initialLine: done
- R2-T12 session restore + ZIP progress/cancel: done
- R2-T13 accessibility/touch target pass: done (Home/Viewer, contentDescription)
- R2-T14 CI release + lint: done
- R2-T15 monochrome icon + splash v31: done
- R2-T16 UrlSafety tách riêng: hoãn (historySafeUrl vẫn ở MainActivity)
- R2-T17 README + ARCHITECTURE: done
- B1 viewer dark/toolbar/clipboard cap: done; B2 browser stats/filter-empty: done; B3 home header/targets/divider: done
- B4 metadata repo card (GitHubMetaClient + RepoMeta trong MainActivity/BrowserScreen): done
- R1 antislop 15 findings: đã sửa 1-15 (Components.kt còn là dead code)
- R2-R2 reader: không trả kết quả, coi như bỏ
## Kết quả cuối
- CI xanh run 49731351179 (commit b4b1033): build 63s, release 85s (R8), lint 87s — cả 3 job success.
- APK debug tải từ artifact: C:\Users\Admin\Desktop\SourceGrabber-debug.apk, 9.888.815 bytes, SHA-256 44E75876880D61A1266BE4C3BD3436C25B8CD2CE2FBECF455FC15C8AD03BD29F.
- 67 unit test pass; audit R2 12 findings đã xử lý 10 (2 mục chấp nhận: manifest fileCount vẫn là tổng snapshot; API<29 lưu app-specific storage; cleartext giữ có chủ đích cho link http người dùng dán).
- Chưa chạy trên thiết bị thật/emulator (không có SDK cục bộ).

# Plan Round 3: đột phá chức năng (GitLab/Gist/tar, highlight stateful, Markdown, preview, filter)
Contract v2: `Models.kt` thêm `SourceRef.GitLab/GitLabFile/Gist/TarFileRef`; `SourceLoader` dispatch theo từng loại. Không thêm dependency.
## Wave 3 — 9 writer + 1 audit song song (ownership rời nhau)
- W3-T1 GitLabClient: default branch, tree phân trang 100/page, subPath, raw URL, self-hosted origin (scheme/cổng), `/-/blob` file; 11 test.
- W3-T2 GistClient: Gist API, Bearer token chỉ gửi api.github.com, sort file, lỗi JSON rõ; 8 test.
- W3-T3 TarClient: tar/tar.gz/tgz trong bộ nhớ, ustar prefix, GNU long name, pax, sanitize+dedupe, cache 1 archive; 11 test.
- W3-T4 GitHubClient BFS fallback: tree truncated → duyệt từng thư mục (400 request/200k entry, dedupe SHA), giữ entry khi thư mục con lỗi; test truncated + child-fail.
- W3-T5 CodeHighlighter: single-pass stateful, comment/string nhiều dòng, raw/template string, annotation/type/tag, 2M char cap; 13 test.
- W3-T6 Markdown parser + screen: heading/list/quote/code fence, inline bold/italic/code/link, copy code, link Intent an toàn; 14 test.
- W3-T7 SourceSearch filters: Regex/Toàn từ/Hoa-thường, lỗi regex tiếng Việt, giữ defaults + 8 test mới.
- W3-T8 BinaryPreview: ảnh sample 2048px (OOM-safe) + hex dump 8KB, offset/ASCII/padding; test hexDump.
- W3-T9 BrowserScreen: long-press multi-select, chọn tất cả theo filter, xuất mục đã chọn, BackHandler; nút "Xem Markdown" ở card README.
- W3-R1 audit foundation: gist revision URL, `.git` suffix, effectiveRef branch, port self-hosted, SessionCodec — đã sửa các mục HIGH/MED khả thi.
## Tích hợp (main)
- Viewer: highlight theo dòng từ TokenSpan, tìm kiếm đè lên màu highlight, BinaryPreview thay card nhị phân, giới hạn 5.000 dòng highlight.
- MainActivity: route `SCREEN_README` (tải README bằng loader, MarkdownScreen), xuất ZIP theo subset đã chọn, deep link `sourcegrabber://open?url=…`.
- Manifest: thêm intent-filter VIEW/BROWSABLE cho deep link; Home gợi ý thêm GitLab repo.
- Hạn chế còn lại: GitLab không token, branch `/` trong `/-/tree` chưa tách, self-hosted cần marker `/-/`; chưa test thiết bị thật.
## Kết quả Round 3
- CI xanh run `49734538297` (commit `bdb9d0f`): build + release (R8) + lint đều success; **157 unit test** pass.
- APK debug: `C:\Users\Admin\Desktop\SourceGrabber-debug.apk`, 9.987.235 bytes, SHA-256 `17585A2C96D550F5E1073765F898B3928C4048EB0DB3770298A67A5AA0F70D5E`.
- Sửa sau CI đỏ: `CodeHighlighter.tripleQuotes` sai kiểu, `TarClient.stringField` thiếu tham số, fixture GNU longname sai typeflag, fake GitLab pagination match nhầm `page=1` trong `per_page=100`, gist revision/`.git` suffix, GitLab self-hosted port/scheme, `effectiveRef` cho file ref.
- Còn lại: chưa chạy thiết bị thật; GitLab branch `/`, self-hosted thiếu marker `/-/`.
