# SourceGrabber

SourceGrabber là ứng dụng Android (Kotlin + Jetpack Compose) nhận một link nguồn do người dùng dán vào, liệt kê toàn bộ file trong nguồn đó, cho phép xem nội dung từng file và xuất toàn bộ thành một file ZIP. Ứng dụng chỉ xin quyền `INTERNET`, không có analytics hay tracking, và dữ liệu tải về chỉ nằm trên máy người dùng.

## Link được hỗ trợ

| Loại link | Ví dụ dạng | Cách lấy danh sách file |
|---|---|---|
| GitHub repository | `https://github.com/{owner}/{repo}` | GitHub API (repo info + Git Trees, `recursive=1`) |
| GitHub tree / thư mục | `https://github.com/{owner}/{repo}/tree/{branch}/{subPath}` | Như trên, lọc theo `subPath` sau khi resolve branch |
| GitHub file (blob) | `https://github.com/{owner}/{repo}/blob/{branch}/{path}` (kể cả `/raw/`) | Một `FileEntry` duy nhất trỏ tới `raw.githubusercontent.com` |
| Raw GitHub file | `https://raw.githubusercontent.com/{owner}/{repo}/{branch}/{path}` | Một `FileEntry` duy nhất |
| Web page | Bất kỳ URL http/https không thuộc các loại trên | HTML + các asset CSS/JS/image cùng origin (tôn trọng `<base href>`) |
| File `.zip` | URL kết thúc bằng `.zip` | Tải ZIP và liệt kê các entry bên trong |

Tên branch chứa dấu `/` (ví dụ `feature/foo`) được tự động nhận diện qua GitHub Branches API. URL thiếu scheme (chỉ có host/path) được tự thêm `https://`. Chỉ chấp nhận http/https, URL chứa khoảng trắng hoặc thiếu host sẽ bị từ chối.

## Tính năng

- **Cây file + thống kê**: màn hình duyệt file dạng cây/thư mục theo snapshot, kèm stat chip (số file, tổng dung lượng, số ngôn ngữ, số file binary).
- **Code viewer**: xem file với số dòng, syntax highlight cơ bản, tìm kiếm trong file, bật/tắt wrap dòng, chỉnh font size (9–18sp), copy/share nội dung hoặc tải file xuống; file lớn chỉ xem phần đầu và có cảnh báo.
- **Tìm kiếm xuyên file (cross-file search)**: quét nội dung các file text theo từ khóa, trả kết quả theo file + số dòng + nội dung dòng, mở thẳng vào viewer tại file đó.
- **Sort / filter / language chips**: tìm theo tên đường dẫn, lọc chỉ file text, lọc theo ngôn ngữ lập trình (chip), sắp xếp theo path/name/size tăng/giảm dần.
- **Export ZIP**: tải từng file và ghi streaming vào ZIP (không giữ toàn bộ repo trong bộ nhớ), kèm `manifest.json` ở gốc ZIP; lưu vào `Downloads/SourceGrabber` qua MediaStore hoặc chia sẻ qua share sheet (FileProvider). ZIP báo rõ số file tải lỗi/thiếu và tôn trọng trạng thái `truncated` của GitHub.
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

- Mỗi lần tải tối đa **64 MB/file** (`HttpTransport.DEFAULT_MAX_BYTES`); file `.zip` đầu vào tối đa **100 MB**, tối đa 100.000 entry, mỗi entry tối đa 64 MB.
- GitHub API không token giới hạn **60 request/giờ** theo IP; khi dùng hết (HTTP 403/429) ứng dụng báo lỗi và gợi ý thêm token. Token hợp lệ giúp tăng giới hạn theo tài khoản.
- Repo quá lớn có thể bị GitHub cắt danh sách cây file (trường `truncated`): ứng dụng hiện cảnh báo và ZIP xuất ra có thể thiếu file; số file thiếu khi export được báo rõ.
- Với trang web, chỉ asset **cùng origin** với trang gốc được lấy (kể cả qua `<base href>`); HTML tối đa 10 MB.
- Viewer chỉ hiển thị phần đầu của file rất lớn (giới hạn preview theo byte và tối đa 20.000 dòng).

## Riêng tư

- Không analytics, không tracking, không quảng cáo; chỉ quyền `INTERNET`.
- GitHub token được mã hóa **AES/GCM/NoPadding** (tag 128 bit) với khóa sinh bởi AndroidKeyStore, lưu Base64 trong SharedPreferences; token plaintext cũ (nếu có) được migrate sang dạng mã hóa và xóa khỏi prefs. Không thể đọc/ghi/xóa token thất bại đều được xử lý không crash.
- History lưu URL đã vệ sinh riêng (`historySafeUrl`): bỏ user-info và fragment, loại query param chứa khóa nhạy cảm (token, password, secret, auth, signature, api_key, key...).
- Nội dung nguồn tải về chỉ nằm trên máy (cache, Downloads qua MediaStore, hoặc chia sẻ theo thao tác của người dùng).

## Architecture

Bản đồ module (chi tiết xem [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)):

- `core/` — hợp đồng dữ liệu (`Models.kt`: `SourceRef`, `FileEntry`, `FileContent`, `SourceSnapshot`, `HttpTransport`), parser URL (`UrlParser.kt` — `SourceUrlParser`), facade tải nguồn (`SourceLoader.kt`), các client theo loại nguồn (`GitHubClient.kt`, `GitHubMeta.kt`, `WebClient.kt`, `ZipClient.kt`, `HttpTransport.kt`), tìm kiếm xuyên file (`SourceSearch.kt`) và tiện ích text (`TextUtils.kt`).
- `data/` — lưu trữ trên máy: `PrefsStore` (history + token), `SecureTokenStore` (AES/GCM qua AndroidKeyStore), `SessionStore` + `SessionCodec` (khôi phục phiên duyệt).
- `ui/` — các màn hình Compose: `HomeScreen`, `BrowserScreen`, `ViewerScreen`, `SearchScreen`, cùng `Theme.kt`, `Highlight.kt`, `Components.kt`; điều hướng và intent nằm trong `MainActivity.kt`.
- `util/` — `Exporter`: build ZIP streaming kèm `manifest.json`, lưu Downloads, chia sẻ file/text.

Test: **67 unit test** trong `app/src/test` (7 file: `UrlParserTest`, `GitHubClientTest`, `GitHubMetaTest`, `WebAndZipTest`, `TextUtilsTest`, `SourceSearchTest`, `SessionCodecTest`).

## CI

Workflow `.github/workflows/build.yml` (chạy trên push `main` trừ thay đổi chỉ gồm `**.md`/`docs/**`, pull request và `workflow_dispatch`; concurrency hủy run cũ cùng ref):

- Job `build`: `./gradlew testDebugUnitTest assembleDebug`, upload artifact `SourceGrabber-debug` (14 ngày).
- Job `release`: `./gradlew assembleRelease`, upload artifact `SourceGrabber-release-unsigned` (APK chưa ký, 14 ngày).
- Job `lint`: `./gradlew lintDebug` (`continue-on-error: true`), upload báo cáo lint kể cả khi lỗi.

Cả ba job dùng Java 17 (temurin), Gradle qua `gradle/actions/setup-gradle`, Android SDK 35, `ubuntu-latest`, và quyền `contents: read`.

## License

No license file yet — all rights reserved.
