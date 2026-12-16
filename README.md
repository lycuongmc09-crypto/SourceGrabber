# SourceGrabber

SourceGrabber là ứng dụng Android (Kotlin + Jetpack Compose) nhận một link nguồn do người dùng dán vào, liệt kê toàn bộ file trong nguồn đó, cho phép xem nội dung từng file và xuất toàn bộ thành một file ZIP. Ứng dụng chỉ xin quyền `INTERNET`, không có analytics hay tracking, và dữ liệu tải về chỉ nằm trên máy người dùng.

## Link được hỗ trợ

| Loại link | Ví dụ dạng | Cách lấy danh sách file |
|---|---|---|
| GitHub repository | `https://github.com/{owner}/{repo}` | GitHub API (repo info + Git Trees, `recursive=1`) |
| GitHub tree / thư mục | `https://github.com/{owner}/{repo}/tree/{branch}/{subPath}` | Như trên, lọc theo `subPath` sau khi resolve branch |
| GitHub file (blob) | `https://github.com/{owner}/{repo}/blob/{branch}/{path}` (kể cả `/raw/`) | Một `FileEntry` duy nhất trỏ tới `raw.githubusercontent.com` |
| Raw GitHub file | `https://raw.githubusercontent.com/{owner}/{repo}/{branch}/{path}` | Một `FileEntry` duy nhất |
| GitLab repository | `https://gitlab.com/{group}/{project}` (self-hosted có `/-/tree` hoặc `/-/blob`) | GitLab API v4 (`/projects/:id/repository/tree`), lấy default branch khi URL không ghi branch |
| GitLab file (blob/raw) | `https://gitlab.com/{group}/{project}/-/blob/{branch}/{path}` | Một `FileEntry` trỏ tới đường dẫn `/-/raw/` |
| GitHub Gist | `https://gist.github.com/{user}/{id}` | GitHub Gist API, liệt kê toàn bộ file trong gist |
| File `.tar` / `.tar.gz` / `.tgz` | URL kết thúc bằng các đuôi này | Tải và giải nén trong bộ nhớ (ustar, GNU long name, pax header) |
| Web page | Bất kỳ URL http/https không thuộc các loại trên | HTML + các asset CSS/JS/image cùng origin (tôn trọng `<base href>`) |
| File `.zip` | URL kết thúc bằng `.zip` | Tải ZIP và liệt kê các entry bên trong |

Tên branch chứa dấu `/` (ví dụ `feature/foo`) được tự động nhận diện qua GitHub Branches API. URL thiếu scheme (chỉ có host/path) được tự thêm `https://`. Chỉ chấp nhận http/https, URL chứa khoảng trắng hoặc thiếu host sẽ bị từ chối. GitLab chạy không cần token (giới hạn theo IP của GitLab); self-hosted giữ nguyên scheme/cổng nếu URL ghi rõ.

## Tính năng

- **Cây file + thống kê**: màn hình duyệt file dạng cây/thư mục theo snapshot, kèm stat chip (số file, tổng dung lượng, số ngôn ngữ, số file binary).
- **Code viewer**: xem file với số dòng, syntax highlight stateful (comment/string nhiều dòng, raw string, template literal; ~20 ngôn ngữ), tìm kiếm trong file, bật/tắt wrap dòng, chỉnh font size (9–18sp), copy/share nội dung hoặc tải file xuống; file lớn chỉ xem phần đầu và có cảnh báo.
- **README Markdown**: card README có nút "Xem Markdown" — render heading, list, quote, code block (copy được), link mở trình duyệt; parser chịu được Markdown lỗi.
- **Xem trước ảnh & nhị phân**: ảnh png/jpg/jpeg/gif/webp/bmp được sample tối đa 2048px; file nhị phân khác hiển thị hex dump 8 KB đầu (offset, hex, ASCII) kèm nút tải/chia sẻ.
- **Tìm kiếm xuyên file (cross-file search)**: quét nội dung các file text theo từ khóa, trả kết quả theo file + số dòng + nội dung dòng, mở thẳng vào viewer tại file đó; bộ lọc Regex, Toàn từ, Hoa/thường (lỗi regex báo rõ bằng tiếng Việt).
- **Sort / filter / language chips**: tìm theo tên đường dẫn, lọc chỉ file text, lọc theo ngôn ngữ lập trình (chip), sắp xếp theo path/name/size tăng/giảm dần.
- **Export ZIP**: tải từng file và ghi streaming vào ZIP (không giữ toàn bộ repo trong bộ nhớ), kèm `manifest.json` ở gốc ZIP; lưu vào `Downloads/SourceGrabber` qua MediaStore hoặc chia sẻ qua share sheet (FileProvider). ZIP báo rõ số file tải lỗi/thiếu và tôn trọng trạng thái `truncated`. Trong màn hình duyệt, nhấn giữ một file để chọn nhiều file rồi chỉ xuất/chia sẻ đúng phần đã chọn.
- **History**: lưu tối đa 20 URL gần nhất; xóa từng mục hoặc xóa hết. URL lưu vào history được vệ sinh (bỏ user-info, fragment và các query param nhạy cảm như token/password/secret/api_key...).
- **Thẻ thông tin GitHub repo**: mô tả, số sao, ngôn ngữ và giấy phép lấy từ GitHub API; lỗi mạng ở bước này không ảnh hưởng danh sách tệp.
- **Khôi phục phiên**: nếu Android thu hồi tiến trình khi đang duyệt, mở lại app sẽ trở về đúng repo và danh sách tệp đang xem.
- **Share intent + launcher shortcuts**: nhận link từ `ACTION_SEND` (lấy URL http(s) đầu tiên trong văn bản được chia sẻ) và từ 3 launcher shortcut có sẵn (GitHub repo mẫu, trang web, file ZIP) qua extra `initial_url`. Link đến từ app khác chỉ được điền sẵn vào ô nhập và cần người dùng bấm "Lấy mã nguồn"; không tự động tải link do app lạ gửi tới.
- **GitHub token (tùy chọn)**: token cá nhân để tăng giới hạn GitHub API, lưu mã hóa AES/GCM bằng AndroidKeyStore (xem mục Riêng tư).

## Cài đặt nhanh

Cách 1 — APK từ CI: mở run mới nhất của workflow `build` trên GitHub Actions, tải artifact `SourceGrabber-debug` (hết hạn sau 14 ngày), giải nén và cài file APK lên thiết bị Android (minSdk 24).

Cách 2 — build trực tiếp từ source:

```bash
./gradlew assembleDebug
# APK tại: app/build/outputs/apk/debug/app-debug.apk
```

Kiểm tra nhanh trước khi build: `./gradlew testDebugUnitTest assembleDebug`.

## Giới hạn

- Mỗi lần tải tối đa **64 MB/file** (`HttpTransport.DEFAULT_MAX_BYTES`); file `.zip`/`.tar` đầu vào tối đa **100 MB**, tối đa 100.000 entry, mỗi entry tối đa 64 MB (tar giải nén trong bộ nhớ nên tốn RAM tương ứng).
- GitHub API không token giới hạn **60 request/giờ** theo IP; khi dùng hết (HTTP 403/429) ứng dụng báo lỗi và gợi ý thêm token. Token hợp lệ giúp tăng giới hạn theo tài khoản.
- GitHub tree quá lớn: ứng dụng tự chuyển sang duyệt BFS theo từng thư mục (tối đa 400 request / 200.000 entry). Nếu chạm trần hoặc một thư mục con lỗi mạng, danh sách giữ những gì đã lấy và bật cảnh báo `truncated`; ZIP vẫn báo số file thiếu.
- GitLab: chưa hỗ trợ token (giới hạn theo IP); branch chứa `/` trong URL `/-/tree/...` chưa phân tách được (dùng URL gốc repo để lấy default branch); self-hosted chỉ nhận diện khi URL có marker `/-/tree|blob|raw`.
- Gist dùng chung giới hạn GitHub API; gist quá lớn có thể bị GitHub trả `truncated` cho từng file.
- Với trang web, chỉ asset **cùng origin** với trang gốc được lấy (kể cả qua `<base href>`); HTML tối đa 10 MB.
- Viewer chỉ hiển thị phần đầu của file rất lớn (giới hạn preview theo byte và tối đa 20.000 dòng); highlight tối đa 5.000 dòng đầu.

## Riêng tư

- Không analytics, không tracking, không quảng cáo; chỉ quyền `INTERNET`.
- GitHub token được mã hóa **AES/GCM/NoPadding** (tag 128 bit) với khóa sinh bởi AndroidKeyStore, lưu Base64 trong SharedPreferences; token plaintext cũ (nếu có) được migrate sang dạng mã hóa và xóa khỏi prefs. Không thể đọc/ghi/xóa token thất bại đều được xử lý không crash.
- History lưu URL đã vệ sinh riêng (`historySafeUrl`): bỏ user-info và fragment, loại query param chứa khóa nhạy cảm (token, password, secret, auth, signature, api_key, key...).
- Nội dung nguồn tải về chỉ nằm trên máy (cache, Downloads qua MediaStore, hoặc chia sẻ theo thao tác của người dùng).

## Architecture

Bản đồ module (chi tiết xem [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)):

- `core/` — hợp đồng dữ liệu (`Models.kt`: `SourceRef`, `FileEntry`, `FileContent`, `SourceSnapshot`, `HttpTransport`), parser URL (`UrlParser.kt` — `SourceUrlParser`), facade tải nguồn (`SourceLoader.kt`), các client theo loại nguồn (`GitHubClient.kt`, `GitLabClient.kt`, `GistClient.kt`, `TarClient.kt`, `GitHubMeta.kt`, `WebClient.kt`, `ZipClient.kt`, `HttpTransport.kt`), highlight (`CodeHighlighter.kt`), Markdown (`Markdown.kt`), tìm kiếm xuyên file (`SourceSearch.kt`) và tiện ích text (`TextUtils.kt`).
- `data/` — lưu trữ trên máy: `PrefsStore` (history + token), `SecureTokenStore` (AES/GCM qua AndroidKeyStore), `SessionStore` + `SessionCodec` (khôi phục phiên duyệt).
- `ui/` — các màn hình Compose: `HomeScreen`, `BrowserScreen`, `ViewerScreen`, `SearchScreen`, `MarkdownScreen`, `BinaryPreview`, cùng `Theme.kt`, `Highlight.kt`, `Components.kt`; điều hướng và intent nằm trong `MainActivity.kt`.
- `util/` — `Exporter`: build ZIP streaming kèm `manifest.json`, lưu Downloads, chia sẻ file/text.

Test: **157 unit test** trong `app/src/test` (14 file: `UrlParserTest`, `UrlParserProvidersTest`, `GitHubClientTest`, `GitLabClientTest`, `GistClientTest`, `TarClientTest`, `GitHubMetaTest`, `WebAndZipTest`, `TextUtilsTest`, `SourceSearchTest`, `SessionCodecTest`, `CodeHighlighterTest`, `MarkdownTest`, `BinaryPreviewTest`).

## CI

Workflow `.github/workflows/build.yml` (chạy trên push `main` trừ thay đổi chỉ gồm `**.md`/`docs/**`, pull request và `workflow_dispatch`; concurrency hủy run cũ cùng ref):

- Job `build`: `./gradlew testDebugUnitTest assembleDebug`, upload artifact `SourceGrabber-debug` (14 ngày); khi test fail còn upload `test-report` (3 ngày) để xem chi tiết.
- Job `release`: `./gradlew assembleRelease`, upload artifact `SourceGrabber-release-unsigned` (APK chưa ký, 14 ngày).
- Job `lint`: `./gradlew lintDebug` (`continue-on-error: true`), upload báo cáo lint kể cả khi lỗi.

Cả ba job dùng Java 17 (temurin), Gradle qua `gradle/actions/setup-gradle`, Android SDK 35, `ubuntu-latest`, và quyền `contents: read`.

## License

No license file yet — all rights reserved.
