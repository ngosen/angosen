<div align="center">

<img src="docs/logo.svg" alt="Logo Ngó Sen" width="128">

# Ngó Sen cho Android

**Bàn phím tiếng Việt cho Android, hỗ trợ Telex, VNI, gợi ý chữ và sửa lỗi khi gõ.**

[![PolyForm Noncommercial](https://img.shields.io/badge/license-PolyForm%20Noncommercial-1f6e5c)](LICENSE)
![Android](https://img.shields.io/badge/Android-8%2B-1f6e5c)
[![Stars](https://img.shields.io/github/stars/ngosen/angosen?style=flat&label=stars&color=c9a96e)](#luot-sao)

[Tính năng](#tinh-nang) · [Riêng tư](#rieng-tu) · [Tải và cài đặt](#tai-va-cai-dat) · [Tự build](#tu-build) · [Báo lỗi](#bao-loi)

</div>

---

Ngó Sen cho Android dùng chung lõi gõ với [Ngó Sen trên Linux](https://github.com/ngosen/ngosen). Bàn phím chạy trên Android 8 trở lên.

Bản APK có trên GitHub. Ngó Sen chưa có trên Google Play.

<table>
  <tr>
    <th>Nền sáng, gợi ý chữ</th>
    <th>Nền tối</th>
  </tr>
  <tr>
    <td><img src="docs/screenshots/keys-light.png" alt="Bàn phím nền sáng có thanh gợi ý chữ" width="360"></td>
    <td><img src="docs/screenshots/keys-dark.png" alt="Bàn phím nền tối" width="360"></td>
  </tr>
  <tr>
    <th>Giao diện Hoa lam</th>
    <th>Lưới công cụ sắp xếp được</th>
  </tr>
  <tr>
    <td><img src="docs/screenshots/theme-hoa-lam.png" alt="Bàn phím với giao diện men gốm Hoa lam" width="360"></td>
    <td><img src="docs/screenshots/tools.png" alt="Lưới công cụ trên bàn phím" width="360"></td>
  </tr>
</table>

## Mục lục

- [✨ Tính năng nổi bật](#tinh-nang)
- [🔒 Riêng tư](#rieng-tu)
- [📥 Tải và cài đặt](#tai-va-cai-dat)
- [📦 Tự build](#tu-build)
- [🔍 Báo lỗi](#bao-loi)
- [🗺️ Dự định](#du-dinh)
- [🏛️ Nguồn gốc & ghi công](#nguon-goc)
- [English](#english)
- [⭐ Lượt sao](#luot-sao)

<a id="tinh-nang"></a>

## ✨ Tính năng nổi bật

### 1. Gõ và sửa lỗi

- **Telex và VNI.** Đổi kiểu gõ ngay từ lưới công cụ. Bàn phím VNI có thêm hàng số.
- **Sửa lỗi trượt phím.** Gõ nhầm `xem phmi` rồi bấm dấu cách, bàn phím sửa thành `xem phim`. Nếu sửa sai ý, bấm xoá lùi ngay để lấy lại chữ đã gõ.
- **Gõ thừa phím vẫn giữ dấu.** Gõ `dduowcjd` rồi bấm dấu cách sẽ ra `được`.
- **Tự thêm dấu.** Gõ `toi di hoc` → `tôi đi học`. Tính năng này mặc định tắt, chữ có dấu vẫn hiện trên thanh gợi ý để bạn chọn.
- **Gõ tắt.** Gõ `đc`, `ko`, `cx` rồi dấu cách sẽ ra `được`, `không`, `cũng`. Mặc định bật. Bạn có thể thêm chữ tắt của mình và tắt từng chữ có sẵn. Đặt `vn` là `Việt Nam` thì gõ `Vn` ra `Việt Nam`, gõ `VN` ra `VIỆT NAM`.
- **Học chữ bạn gõ.** Bàn phím nhớ những chữ và cụm chữ bạn hay dùng. Bạn có thể thêm tên riêng hoặc xoá từng chữ đã học.
- **Sao lưu ra tệp.** Trong trang **Sao lưu** của phần cài đặt, bạn có thể lưu cài đặt, gõ tắt, giao diện tự tạo kèm ảnh nền và thói quen chạm vào một tệp, rồi dùng **Khôi phục từ tệp…** để chọn phần muốn lấy lại. Bật **Kèm chữ đã học** để lưu thêm chữ đã học và emoji bạn đã chọn cho từng chữ. Chữ đã học cũng lưu riêng được thành tệp dùng chung với Ngó Sen trên máy tính.
- **Gõ vuốt.** Rê ngón qua các chữ không dấu rồi nhấc tay để gõ cả từ. Chạm phím dấu ngay sau đó để đổi dấu. Gõ vuốt mặc định tắt và chưa dùng được khi chia đôi bàn phím.

### 2. Tiện tay trên điện thoại

- **Bàn phím một tay, bàn phím nổi và chia đôi.** Dồn phím về bên trái hoặc bên phải, kéo bàn phím nổi đến chỗ thuận tay, hoặc chia đôi bàn phím trên máy tính bảng và điện thoại khi xoay ngang.
- **Bảng nhớ tạm.** Chạm để dán lại chữ vừa sao chép, giữ lâu để ghim hoặc xoá. Có thể bật thêm chế độ giữ ảnh.
- **Emoji.** Tìm emoji bằng tiếng Việt hoặc chọn ngay từ gợi ý khi gõ.
- **Di chuyển con trỏ.** Giữ phím cách rồi rê ngón để dời con trỏ. Vuốt ngang phím cách để đổi tiếng Việt và tiếng Anh.
- **Giữ phím.** Giữ phím chữ để gõ số và ký hiệu ở góc phím. Giữ nguyên âm rồi trượt để chọn chữ có dấu. Giữ phím xoá lâu để xoá cả từ.
- **Sửa văn bản.** Có bảng phím riêng để di chuyển con trỏ, chọn chữ, cắt, chép và dán, cùng các nút Hoàn tác và Làm lại.
- **Nhập bằng giọng nói.** Nhận dạng ngay trên máy từ Android 13 trở lên, hoặc chuyển sang bàn phím giọng nói của Google.

### 3. Giao diện

- **Nền sáng và tối.** Chọn theo giao diện của máy hoặc đặt riêng cho bàn phím. Có nhiều màu và bộ giao diện men gốm Ngọc rạn, Hoa lam, Da lươn.
- **Ảnh nền riêng.** Dùng ảnh của bạn làm nền bàn phím, chỉnh vị trí, độ phóng to và độ mờ.
- **Kích thước bàn phím.** Chỉnh chiều cao, bề ngang khi xoay ngang máy, độ nâng bàn phím, phông chữ và cỡ chữ trên phím.
- **Thanh công cụ và lưới công cụ.** Giữ rồi kéo các nút để đổi vị trí. Có thể ẩn những nút ít dùng.
- **Rung và tiếng phím.** Chỉnh độ rung, chọn tiếng phím của máy hoặc tiếng phím cơ. Tiếng phím mặc định tắt.

<a id="rieng-tu"></a>

## 🔒 Riêng tư

Ngó Sen không xin quyền `INTERNET`. Chữ đã học chỉ được lưu trên máy, trừ khi bạn chọn sao lưu ra tệp hoặc kèm vào bản sao lưu của Android. Bản sao lưu đó nằm trong tài khoản Google của bạn, được mã hoá bằng khoá màn hình và tắt được trong cài đặt. Bạn có thể tắt học chữ hoặc xoá những chữ bàn phím đã học trong cài đặt.

Bàn phím nhớ ngón tay bạn hay chạm lệch về phía nào trên từng phím để nhận đúng phím hơn. Dữ liệu này chỉ nằm trên máy và trong tệp bạn tự sao lưu (không có trong bản sao lưu của Android), xoá được bằng **Quên thói quen chạm** ở trang **Học chữ bạn gõ** trong cài đặt.

Trong ô mật khẩu, Ngó Sen không học chữ, không giữ nội dung vừa sao chép và không đưa ra gợi ý riêng. Android vẫn có thể hiện gợi ý điền tự động của hệ thống. Bàn phím không ghi log chữ hay phím bạn gõ.

Google đảm nhiệm việc nhận dạng giọng nói. Có hai cách dùng.

- **Ngay trong Ngó Sen.** Google nhận dạng giọng nói trên máy. Cần Android 13 trở lên, quyền micro và có thể phải tải gói tiếng Việt.
- **Bàn phím giọng nói của Google.** Cách này có thể dùng mạng và không cần cấp quyền micro cho Ngó Sen.

Ngó Sen không lưu giọng nói và không học từ những chữ đã nói.

<a id="tai-va-cai-dat"></a>

## 📥 Tải và cài đặt

1. Tải tệp APK từ [bản phát hành mới nhất trên GitHub](https://github.com/ngosen/angosen/releases/latest) về điện thoại rồi mở tệp.
2. Nếu Android hỏi, cho phép trình duyệt hoặc trình quản lý tệp cài ứng dụng. Play Protect có thể cảnh báo vì ứng dụng được cài ngoài Google Play.
3. Mở Ngó Sen, bấm **Mở danh sách bàn phím** rồi bật Ngó Sen. Quay lại, bấm **Chọn bàn phím** và chọn Ngó Sen.

Khi bật, Android sẽ cảnh báo bàn phím có thể thu thập chữ bạn gõ. Đây là cảnh báo chung cho mọi bàn phím cài thêm. Ngó Sen không xin quyền mạng.

Ngó Sen không tự cập nhật. Khi có bản mới, tải tệp APK mới rồi cài đè lên bản đang dùng.

<a id="tu-build"></a>

## 📦 Tự build

Cần có:

- JDK 17 trở lên.
- Android SDK, khai báo qua `ANDROID_HOME` hoặc `sdk.dir` trong `local.properties`.
- Android NDK đúng phiên bản `ndkVersion` trong [app/build.gradle.kts](app/build.gradle.kts).
- Rust và Cargo với ba target Android.

```sh
rustup target add aarch64-linux-android armv7-linux-androideabi x86_64-linux-android
```

Cấu hình build hiện dùng toolchain NDK dành cho Linux x86_64.

**Tạo APK**

```sh
./gradlew assembleDebug
```

APK nằm trong `app/build/outputs/apk/debug/`.

**Cài lên điện thoại đang kết nối hoặc máy giả lập**

```sh
./gradlew installDebug
```

Sau khi cài, mở Ngó Sen và làm theo hướng dẫn để bật và chọn bàn phím.

**Chạy toàn bộ kiểm tra trước khi merge mã**

```sh
tools/check.sh
```

<a id="bao-loi"></a>

## 🔍 Báo lỗi

Bạn có thể [báo lỗi hoặc đề xuất tính năng](https://github.com/ngosen/angosen/issues/new/choose) trên GitHub. Muốn hỏi cách dùng thì vào phần [Thảo luận](https://github.com/ngosen/angosen/discussions).

Nếu bàn phím bị sập hoặc đứng, mở cài đặt Ngó Sen → **Trợ giúp và giới thiệu** → **Sao chép báo lỗi** rồi dán vào issue. Báo cáo có thông tin phiên bản, loại máy và chỗ hỏng trong mã, không chứa chữ bạn đã gõ.

Nếu gặp lỗi khi gõ, gửi kèm kiểu gõ đang dùng, các phím đã bấm và chữ bạn muốn gõ. Đừng đưa nội dung riêng tư hay mật khẩu vào báo cáo lỗi.

<a id="du-dinh"></a>

## 🗺️ Dự định

**BiAn**, kiểu gõ tắt đang được nghiên cứu trong dự án Ngó Sen, sẽ được bổ sung sau.

Xem [lộ trình phát triển](docs/ROADMAP.md).

<a id="nguon-goc"></a>

## 🏛️ Nguồn gốc & ghi công

- Ai cũng có thể dùng Ngó Sen cho Android miễn phí, kể cả trong công việc. Bạn có thể xem, sửa và chia sẻ mã nguồn cho mục đích phi thương mại. Muốn bán ứng dụng hoặc mã nguồn, hay đưa chúng vào sản phẩm hoặc dịch vụ thương mại, bạn cần được chủ sở hữu bản quyền cho phép trước bằng văn bản. Xem [giấy phép PolyForm Noncommercial 1.0.0](LICENSE) và [NOTICE.md](NOTICE.md).
- [Lõi gõ](https://github.com/ngosen/ngosen) và [Tim Sen](https://github.com/ngosen/timsen) vẫn theo giấy phép GPL/LGPL trong kho mã riêng. Ba tệp `engine/mod.rs`, `macro_table.rs` và `time_format.rs` của lõi gõ giữ thông báo bản quyền của Luong Thanh Lam, CSSlayer và Nguyen Hoang Ky, với phần mã của họ theo LGPL-2.1-or-later.
- Khi gửi thay đổi, bạn xác nhận mình có quyền đóng góp, giữ bản quyền và cho phép chủ sở hữu bản quyền của dự án sử dụng và cấp phép phần đóng góp theo bất kỳ điều khoản nào, kể cả cho mục đích thương mại.
- Lõi gõ dùng bản Rust [bamboo-core](https://github.com/bamboo-vi/bamboo-core) của [@nguyen10t2](https://github.com/nguyen10t2), port từ bản Go [bamboo-core](https://github.com/BambooEngine/bamboo-core) của [@t1ld3x](https://github.com/t1ld3x), giấy phép **MIT**.
- Cách đọc nét vuốt có phần chuyển thể từ [VietTelex](https://github.com/ptrinh/VietTelex) của Phil Trinh, giấy phép **MIT**.
- Danh sách chính tả tiếng Việt do Ngó Sen tự lập: chọn chữ theo số lần gặp trong dữ liệu [FineWeb-2](https://huggingface.co/datasets/HuggingFaceFW/fineweb-2) (ODC-By 1.0) và luật chính tả, rồi đọc soát lại.

<details>
<summary>Dữ liệu, phông chữ và giấy phép đi kèm</summary>

- Các danh sách từ tiếng Anh trong `app/src/main/assets/words/` do Ngó Sen tự lập từ [Moby Words](https://en.wikipedia.org/wiki/Moby_Project) của Grady Ward (phạm vi công cộng) và số lần gặp trong Wikipedia, Wikiquote, Wikivoyage, Wikibooks tiếng Anh (CC BY-SA 4.0). Giấy phép nằm trong các tệp `.license` đi kèm. Script `tools/word-lists.sh` lấy `english-common.txt` và `keep-words.txt` từ phiên bản lõi được ghim trong `core-jni/Cargo.toml`; `tools/english-words.py` tạo danh sách từ gợi ý `english-offers.txt`.
- APK chứa bảng từ dùng để đoán dấu (`diacritics.timsen`, CC BY-SA 4.0 và ODC-By 1.0) và danh sách tên riêng (`diacritics.names`, CC0 1.0). Khi build, tác vụ `coreData` sao chép các tệp này cùng giấy phép từ mã nguồn lõi mà Cargo tải về theo commit đã ghim.
- Dữ liệu emoji và tên tiếng Việt của chúng lấy từ Unicode và CLDR, giấy phép Unicode 3.0.
- Ba tiếng phím Đầm, Đanh và Đệm do Ngó Sen tự tạo bằng `tools/made-key-sounds.py`.
- Tiếng phím cơ lấy từ [kbsim](https://github.com/tplai/kbsim) của Thomas Lai, giấy phép MIT.
- Phông chữ và tiếng phím trong `app/src/main/assets/` có tệp giấy phép đi kèm.

Có thể xem mã nguồn, nguồn dữ liệu và toàn văn giấy phép trong cài đặt Ngó Sen → **Trợ giúp và giới thiệu** → **Nguồn dữ liệu và giấy phép**.

</details>

<a id="english"></a>

## English

Ngó Sen is a Vietnamese keyboard for Android 8 and later.

It shares its typing core with [Ngó Sen for Linux](https://github.com/ngosen/ngosen) and supports Telex, VNI, word suggestions, typo correction, custom themes and swipe typing.

The project is under active development. Under the [PolyForm Noncommercial License 1.0.0](LICENSE) and [NOTICE.md](NOTICE.md), anyone can use the app for free, including at work, and can view, modify, and share the source for noncommercial purposes. Selling the app or its code, or including either in a commercial product or service, requires prior written permission from the copyright holder. The APK is available on [GitHub](https://github.com/ngosen/angosen/releases/latest). Ngó Sen is not yet on Google Play. Build instructions are available [above](#tu-build).

<a id="luot-sao"></a>

## ⭐ Lượt sao

<a href="https://www.star-history.com/#ngosen/angosen&amp;Date">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="https://api.star-history.com/svg?repos=ngosen/angosen&amp;type=Date&amp;theme=dark">
    <img alt="Biểu đồ lượt sao GitHub của Ngó Sen cho Android theo thời gian" src="https://api.star-history.com/svg?repos=ngosen/angosen&amp;type=Date" width="600">
  </picture>
</a>
