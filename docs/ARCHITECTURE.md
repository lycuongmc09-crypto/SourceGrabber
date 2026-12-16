# Architecture — SourceGrabber

Tài liệu này mô tả kiến trúc thực tế của SourceGrabber theo mã nguồn hiện tại (`core/`, `data/`, `ui/`, `util/`). App là Android Kotlin + Jetpack Compose, `minSdk 24`, `targetSdk/compileSdk 35`, Java/Kotlin JVM target 17 (`app/build.gradle.kts`).

## Luồng dữ liệu (data flow)

```
Người dùng dán link / share intent / launcher shortcut
        |
        v
MainActivity.extractUrlFromIntent()      (ACTION_SEND -> URL đầu tiên; extra "initial_url" -> shortcut)
        |
        v
SourceUrlParser.parse(raw) : Result<SourceRef>     (core/UrlParser.kt)
        |
        v
SourceLoader.load(ref) : SourceSnapshot            (core/SourceLoader.kt, facade)
   |--> GitHubClient   (SourceRef.GitHub / GitHubFile)
   |--> RawFile        (snapshot 1 entry, không gọi mạng)
   |--> WebClient      (SourceRef.WebPage)
   |--> ZipClient      (SourceRef.ZipFileRef)
        |
        v
SourceSnapshot (displayName, sourceUrl, entries, resolvedBranch, resolvedSubPath, truncated)
        |
        +--> BrowserScreen  (cây file, stats, sort/filter/language chips, cảnh báo truncated)
        +--> ViewerScreen   (fetchContent theo entry, số dòng, highlight, tìm trong file)
        +--> SearchScreen   (SourceSearcher quét nội dung nhiều file)
        |
        v
Exporter.buildZip(...) -> manifest.json + từng entry (fetchContent streaming)
        -> saveToDownloads() (MediaStore) hoặc shareFile() (FileProvider)
```

- UI chỉ nói chuyện với `SourceLoader` (cả `load` danh sách lẫn `fetchContent` từng file); UI không tự gọi HTTP.
- `MainActivity` (`AppRoot`) giữ state điều hướng `home | browser | viewer`, giữ `ref`/`snapshot` hiện tại, chạy load trên `Dispatchers.IO`, lưu session + history sau khi load thành công, và điều phối export ZIP (tiến độ, hủy, lưu Downloads hoặc share).
- `SourceLoader(token)` khởi tạo một `UrlConnectionTransport` dùng chung và ba client `GitHubClient` (kèm token), `WebClient`, `ZipClient`. Đổi token tạo loader mới (`remember(token)` trong `MainActivity`).

## Contract types (hợp đồng dữ liệu)

Định nghĩa trong `core/Models.kt`:

| Type | Vai trò |
|---|---|
| `SourceRef` (sealed interface) | Kết quả parse URL: `GitHub(owner, repo, branch?, subPath)`, `GitHubFile(owner, repo, branch?, path)`, `RawFile(url, fileName)`, `WebPage(url)`, `ZipFileRef(url, fileName)`; mỗi loại có `canonicalUrl()` dùng cho history/snapshot. |
| `FileEntry(path, size=-1, kind=TEXT, sourceUrl?)` | Một file trong snapshot. `size = -1` nghĩa là chưa biết. Với entry từ ZIP, `sourceUrl` luôn `null` (ZIP gốc được tải lại khi cần nội dung). |
| `FileKind` (`TEXT`/`BINARY`) | Phân loại hiển thị; `TextUtils.detectKind` có thể hiệu chỉnh lại theo bytes thật khi fetch. |
| `FileContent(entry, bytes)` | Nội dung một file đã tải; `text` là UTF-8 lazy, `null` nếu `BINARY`. |
| `SourceSnapshot(displayName, sourceUrl, entries, resolvedBranch?, resolvedSubPath?, truncated)` | Toàn bộ kết quả của một lần `load`. `totalSize` = tổng `size > 0` của các entry. |
| `HttpTransport` (interface) | `get(url, headers, maxBytes): ByteArray` và `getText(...)`; mặc định `DEFAULT_MAX_BYTES = 64 MB`. Triển khai: `UrlConnectionTransport` (HttpURLConnection, tối đa 5 redirect). |
| `SourceException` / `HttpStatusException(status, url)` | Lỗi nghiệp vụ dùng chung; HTTP status được giữ nguyên để `friendlyError` map sang thông báo thân thiện. |

Tiện ích liên quan: `Urls.encodeSegment`/`encodePath` (percent-encode từng segment, giữ `/` làm phân cách), `TextUtils` (phân loại file/ngôn ngữ, sanitize đường dẫn ZIP, format dung lượng).

## Phân loại URL — SourceUrlParser

`SourceUrlParser.parse` trả `Result<SourceRef>` (không throw ra ngoài; `SourceException` và `URISyntaxException` được bọc thành `Result.failure`):

1. Chuẩn hóa: trim, từ chối URL trống/có khoảng trắng; tự thêm scheme (`//host` -> `https:`, `host/path` -> `https://...` khi phần đầu trông như host hoặc có port hợp lệ); chỉ chấp nhận scheme `http`/`https` và phải có host.
2. `github.com`/`www.github.com`: 1 segment -> lỗi (owner không phải repo); 2 segment -> `GitHub`; segment thứ 3 là `tree` -> `GitHub(branch=seg[3], subPath=phần còn lại)`; `blob`/`raw` -> `GitHubFile`; còn lại: `.zip` -> `ZipFileRef`, khác -> `WebPage`. Owner/repo được validate theo regex `[A-Za-z0-9_.\-]+` (loại `.`/`..`) và bỏ hậu tố `.git`.
3. `raw.githubusercontent.com`: cần đủ owner/repo/branch/path -> `GitHubFile` (branch/path ở bước này vẫn có thể mơ hồ, xem mục resolve bên dưới).
4. Host khác: đuôi `.zip` -> `ZipFileRef`, ngược lại `WebPage` (giữ query).

## Branch / subPath resolution (GitHub)

Vấn đề: từ URL `/tree/feature/foo/src`, không tách được branch là `feature` hay `feature/foo` chỉ bằng chuỗi. `GitHubClient` xử lý bằng cách thử các tiền tố dài nhất trước, kiểm tra qua Branches API:

- `splitBranchAndRest(full, requireRest, isBranch)`: tách `full` thành các segment, thử candidate từ dài nhất xuống ngắn nhất, candidate đầu tiên được `branchExists` chấp nhận là branch, phần còn lại là rest. Với file (`GitHubFile`) đặt `requireRest=true` để luôn còn path phía sau; với tree thì rest có thể rỗng.
- `branchExists`: gọi `GET /repos/{owner}/{repo}/branches/{branch}`; HTTP 404 -> `false`, lỗi khác -> throw.
- Nếu URL repo không có branch: lấy `default_branch` từ `GET /repos/{owner}/{repo}` qua `parseDefaultBranch`, fallback `"main"` khi thiếu/không parse được.
- Sau đó lấy cây: `GET /repos/{owner}/{repo}/git/trees/{branch}?recursive=1`; `parseTreeJson` chỉ giữ entry `type == "blob"`, cắt prefix `subPath` khỏi mỗi path (entry nằm ngoài prefix bị bỏ), đặt `sourceUrl` = raw URL theo full path. `parseTreeTruncated` đọc trường `truncated` của GitHub vào snapshot.
- Kết quả resolve được ghi vào `snapshot.resolvedBranch`/`resolvedSubPath`; `SourceLoader.effectiveRef` trả về một `SourceRef.GitHub` đã cập nhật để các lần `fetchContent` sau dùng đúng branch. `fetchContent` cho GitHub tải từ `entry.sourceUrl` (hoặc dựng lại raw URL), kèm header `Authorization: Bearer {token}` khi có token.
- `loadFile` cho `GitHubFile` cũng resolve tương tự và tạo snapshot một entry; `GitHubMetaClient` (`GitHubMeta.kt`) cung cấp metadata repo phụ trợ.

## Web và ZIP clients

- `WebClient.load`: tải HTML (tối đa 10 MB), trích xuất các tham chiếu CSS/JS/image, chỉ giữ asset **cùng origin** với trang (đã xử lý `<base href>` và URL tương đối), mỗi asset thành một `FileEntry` kèm `sourceUrl` tuyệt đối; `fetchContent` tải theo `sourceUrl` của entry.
- `ZipClient.load`: tải ZIP đầu vào (tối đa 100 MB), duyệt entry (tối đa 100.000 entry, mỗi entry tối đa 64 MB khi trích xuất), tạo `FileEntry` với `sourceUrl = null`; dirs bị bỏ qua, entry hợp lệ được sanitize đường dẫn.
- Raw file (`SourceRef.RawFile`): snapshot một entry ngay tại `SourceLoader`, nội dung tải trực tiếp từ `entry.sourceUrl` khi mở.

## Export ZIP (streaming)

`util/Exporter.buildZip(context, ref, snapshot, loader, onProgress, onFile, isCancelled)` chạy trên `Dispatchers.IO`:

1. Ghi entry đầu tiên `manifest.json`: `{app: "SourceGrabber", sourceUrl, displayName, exportedAt (UTC ISO-8601), fileCount}`.
2. Với từng entry: gọi `loader.fetchContent(ref, entry)` rồi ghi thẳng vào `ZipOutputStream` (UTF-8) — không giữ toàn bộ nguồn trong bộ nhớ. Đường dẫn được `TextUtils.sanitizeZipPath` (entry không hợp lệ bị tính là failure), tên trùng được đổi bằng hậu tố `_1`, `_2`... (`uniqueName`).
3. Lỗi từng file không dừng export: đếm `failed` và tiếp tục; chỉ khi không ghi được file nào (`written == 0`) mới xóa file tạm và throw `SourceException`. Hủy qua `isCancelled` -> `CancellationException` với thông báo tiếng Việt.
4. Sau build: `saveToDownloads` ghi vào `Downloads/SourceGrabber` qua MediaStore trên API 29+ (file tạm ở cache `exports/`, đặt `IS_PENDING` khi ghi rồi mới công bố), hoặc `shareFile` chia sẻ qua FileProvider. `MainActivity.exportZip` gắn thêm cảnh báo vào thông báo kết quả khi có `failed > 0` hoặc `snapshot.truncated`.

## Session restore

- Sau mỗi lần load thành công, `SessionStore.save(effectiveRef, snapshot)` lưu phiên hiện tại; `SessionCodec` encode snapshot thành chuỗi JSON (giới hạn 20.000 entry) vào SharedPreferences (`sourcegrabber_sessions`), tối đa 2.000.000 ký tự.
- Khi tiến trình bị tái tạo (`savedInstanceState != null` và đang ở màn hình browser), `LaunchedEffect` trong `MainActivity` nạp lại session từ `SessionStore.load()` trên IO và khôi phục `ref` + `snapshot` mà không gọi lại mạng.
- History lưu riêng trong `PrefsStore` (tối đa 20 URL), không phụ thuộc session.

## Error mapping

- `UrlConnectionTransport`/`HttpTransport`: HTTP status khác 2xx -> `HttpStatusException(status, url)`; giới hạn byte vượt quá -> `SourceException`; redirect quá 5 lần -> lỗi. Giới hạn 64 MB mặc định áp dụng cho mọi `get` trừ khi client truyền `maxBytes` khác (trang web 10 MB, ZIP 100 MB).
- `friendlyError(e)` trong `MainActivity` map lỗi sang thông báo tiếng Việt hiển thị bằng Snackbar: 404 "không tìm thấy tài nguyên", 403 (chú thích hết lượt GitHub không token, gợi ý thêm token), 429 "quá nhiều yêu cầu", HTTP khác "lỗi máy chủ"; `UnknownHostException`/`ConnectException`/`SocketTimeoutException` -> lỗi kết nối mạng; `SourceException` -> giữ message; còn lại dùng message gốc hoặc thông báo chung. `CancellationException` luôn được re-throw, không bị map thành lỗi.
- Lỗi parse URL hiển thị ngay qua Snackbar mà không vào trạng thái loading.

## Riêng tư và lưu trữ (data layer)

- `PrefsStore`: history (JSONArray trong SharedPreferences `sourcegrabber`) và token. Token đi qua `SecureTokenStore`: mã hóa AES/GCM/NoPadding (khóa AES trong AndroidKeyStore, IV ngẫu nhiên lưu kèm ciphertext, tag 128 bit), Base64 lưu vào prefs; load token plaintext legacy (khóa `github_token`) sẽ migrate sang dạng mã hóa và xóa bản plaintext. Mọi thao tác token không throw ra ngoài.
- History chỉ lưu URL đã qua `historySafeUrl`: bỏ user-info và fragment, loại các query param có khóa chứa `token/password/passwd/secret/auth/signature/sig/access_key/api_key/apikey/key`.
- Session codec giới hạn độ dài để tránh phình SharedPreferences; dữ liệu phiên không chứa nội dung file (chỉ ref + danh sách entry).

## Test strategy

- Unit test thuần JVM trong `app/src/test/java/com/sourcegrabber/app` — **67 test** trong 7 file (`@Test`): `UrlParserTest` (13) phân loại/chuẩn hóa URL, `GitHubClientTest` (11) parse tree/branch resolution/default branch, `GitHubMetaTest` (5), `WebAndZipTest` (14) trích xuất asset cùng origin và giới hạn ZIP, `TextUtilsTest` (7), `SourceSearchTest` (7) quét nội dung xuyên file, `SessionCodecTest` (10) encode/decode phiên và giới hạn entry.
- Không có instrumented/UI test; kiểm tra giao diện dựa vào chạy tay trên thiết bị/emulator.
- CI (`.github/workflows/build.yml`): job `build` chạy `testDebugUnitTest` + `assembleDebug` và upload APK debug; job `release` chạy `assembleRelease` (APK chưa ký); job `lint` chạy `lintDebug` với `continue-on-error: true` và upload báo cáo. Tất cả dùng Java 17, Android SDK 35, Gradle wrapper qua `gradle/actions/setup-gradle`.
