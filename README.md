# SourceGrabber

App Android nhẹ (Kotlin + Jetpack Compose) lấy **toàn bộ mã nguồn từ một link người dùng dán vào**:

- Link GitHub repo / thư mục (`/tree/...`) / file (`/blob/...`) — liệt kê toàn bộ cây tệp qua Git Trees API, tải nội dung theo nhu cầu.
- Link raw file, trang web (HTML + CSS/JS/assets cùng origin), file `.zip` trực tiếp.
- Duyệt cây tệp, tìm kiếm, xem code có số dòng + highlight cú pháp cơ bản, tìm trong file, copy/share, tải **ZIP toàn bộ** về thư mục Downloads hoặc chia sẻ.

Chỉ quyền INTERNET. Không quảng cáo, không tracking. Mã nguồn tải về chỉ nằm trên máy người dùng.

Build: `./gradlew testDebugUnitTest assembleDebug` (CI GitHub Actions đính kèm APK debug).
