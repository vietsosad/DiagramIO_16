# Kịch bản demo pha 2 bằng Swagger UI

Tài liệu cho người trình bày, dùng khi tập và khi lên sân khấu. Mỗi bước gồm:

- **Thao tác**: bấm gì, dán gì.
- **Kết quả**: phải thấy gì.
- **Ý nghĩa**: bên trong hệ thống xảy ra gì, chứng minh cải tiến nào.
- **Nói**: câu để nói khi trình bày.

## Mục lục

- [0. Bức tranh chung](#0-bức-tranh-chung)
- [1. Thứ tự trình bày](#1-thứ-tự-trình-bày)
- [2. Khởi động hệ thống](#2-khởi-động-hệ-thống)
- [3. Ba quy tắc khi dùng Swagger](#3-ba-quy-tắc-khi-dùng-swagger)
- [4. Phần A: chuẩn bị](#4-phần-a-chuẩn-bị)
- [5. Phần B: trên sân khấu](#5-phần-b-trên-sân-khấu)
- [6. Sau buổi trình bày](#6-sau-buổi-trình-bày)
- [7. Gặp lỗi thì xem bảng này](#7-gặp-lỗi-thì-xem-bảng-này)
- [8. Bản demo ngắn (khoảng 6 phút)](#8-bản-demo-ngắn-khoảng-6-phút)

> Ít thời gian? Dùng thẳng [mục 8](#8-bản-demo-ngắn-khoảng-6-phút): bốn demo liền một mạch, chỉ cần mục 2 để bật hệ thống.

---

## 0. Bức tranh chung

Mỗi lần bấm **Execute** trong Swagger UI, trình duyệt gửi một request HTTP thật tới `localhost:8080`. Đường đi:

```
Swagger UI (trình duyệt)
   → Nginx (cổng 8080, container nginx-1): chọn một trong hai instance API
      → app-1 hoặc app-2 (hai bản sao của cùng một ứng dụng)
           → Redis: cache dùng chung, bộ đếm giới hạn đăng nhập, kênh báo tin giữa hai instance
           → PostgreSQL: dữ liệu gốc, hàng đợi job xuất file
   worker-1: tiến trình riêng, lấy job xuất file từ PostgreSQL để vẽ
```

Mọi demo bên dưới đều chạy trên đúng 6 container này. Đây là kiến trúc pha 2 đang chạy thật, không phải mô phỏng.

## 1. Thứ tự trình bày

Xen kẽ slide và demo. Tổng thời gian khoảng 18 phút.

| Slide | Demo | Mục |
|---|---|---|
| Giới thiệu, kiến trúc pha 2 | Mở Docker Desktop, chỉ 6 container của nhóm `diagramio` | 0 |
| B1: giảm câu SQL | Không demo trực tiếp, dùng bảng số SQL mỗi request | – |
| B2, B3: cache, link chia sẻ | ETag → 304; thu hồi link → 404 ngay | 5.1, 5.2 |
| B4: nhiều instance | Vòng PowerShell + Stop app-1 | 5.3 |
| B8: sửa cộng tác | Hai PATCH cùng `baseVersion` 2, PUT bị 409 | 5.4 |
| B5: chống dò mật khẩu | 6 lần đăng nhập sai → 429 | 5.5 |
| B6: xuất file qua hàng đợi | Xuất PNG → 202 → done → tải ảnh | 5.6 |
| B7, kết quả C0 → C-final, QA | Không demo, dùng biểu đồ trong README | – |

Access token chỉ sống 15 phút, nên đăng nhập lại ngay sau demo B5 (mục 5.5 đã ghi sẵn bước này).

## 2. Khởi động hệ thống

Làm trước giờ trình bày khoảng 10 phút.

1. Mở **Docker Desktop**, chờ tới khi nó báo *Engine running*.
2. Mở terminal ở thư mục repo, chạy:
   ```
   docker compose -f docker-compose.yml -f docker-compose.scale.yml up -d --build --scale app=2
   ```
   Lệnh này bật 6 container: `nginx-1`, `app-1`, `app-2`, `worker-1`, `diagramio_db` (PostgreSQL), `diagramio_redis`.
3. Chờ khoảng 30-60 giây cho hai instance API khởi động xong, rồi mở trình duyệt tại `http://localhost:8080/swagger-ui.html`.
4. **Chỉ cần làm khi chưa có tài khoản** (lần đầu chạy, hoặc sau khi đã chạy `down -v` ở mục 6):
   - Mở **Auth** → `POST /api/v1/auth/register` → **Try it out**.
   - Trong *Request body*, bấm Ctrl+A, xóa, rồi dán:
     ```json
     {"username": "uet", "email": "uet@gmail.com", "password": "uet123456"}
     ```
   - Bấm **Execute**. Kết quả **201** là xong. Nếu được **409** thì tài khoản đã có sẵn, bỏ qua bước này.

## 3. Ba quy tắc khi dùng Swagger

1. **Có body thì luôn Ctrl+A, xóa, rồi mới dán.** Swagger luôn điền sẵn một ví dụ mẫu, chẳng hạn `"baseVersion": 41` hay `"clientId": "tab-9f2a"`. Bấm Execute khi ví dụ mẫu còn đó sẽ ra lỗi khó hiểu.
2. **Kết quả thật nằm ở khung *Server response*,** ngay dưới *Request URL*. Phần *Responses* phía dưới chỉ là tài liệu mẫu (ví dụ `"node n9 does not exist"`, `"version": 42`), không phải kết quả vừa nhận.
3. **Trước khi Execute, nhìn khung *Curl*** để chắc request đúng: có dòng `Authorization: Bearer eyJ...` và body đúng như vừa dán.

Mở sẵn một Notepad để giữ các mã sẽ cần dán lại:

| Mã | Lấy ở đâu |
|---|---|
| **ID-SƠ-ĐỒ** | trường `"id"` khi tạo sơ đồ (A3) |
| **ID-LINK**, **TOKEN-LINK** | trường `"id"` và `"shareToken"` khi tạo link (mục 5.2) |
| **ID-JOB** | trường `"id"` khi tạo job xuất file (mục 5.6) |

Các ô tham số như `id` chỉ nhận mã dạng `2d1641a7-920a-43bb-9e13-ba5acf2279d8`. Đừng gõ nguyên chữ `ID-SƠ-ĐỒ` vào.

---

## 4. Phần A: chuẩn bị

Làm trước khi lên, không trình bày.

Các body ở Phần B viết sẵn cho một sơ đồ **đang ở version 2**. Vì vậy, mỗi lần tập và trước buổi trình bày thật, hãy **tạo một sơ đồ mới** (A3, A4). Nếu đã quá 15 phút kể từ lúc đăng nhập, làm lại A1 và A2.

### A1. Đăng nhập

**Thao tác:**
1. Mở nhóm **Auth** → bấm `POST /api/v1/auth/login` → **Try it out**.
2. Trong *Request body*, bấm Ctrl+A, xóa, rồi dán:
   ```json
   {"email": "uet@gmail.com", "password": "uet123456"}
   ```
3. Bấm **Execute**.
4. Copy chuỗi `accessToken`: phần giữa hai dấu ngoặc kép, bắt đầu bằng `eyJ`.

**Kết quả:** **200**, body có `accessToken`, `refreshToken` và `"tokenType": "Bearer"`.

**Ý nghĩa:**
- Server kiểm tra mật khẩu bằng BCrypt rồi cấp access token dạng JWT, sống 15 phút.
- JWT tự mang chữ ký, nên **instance nào cũng tự kiểm tra được** mà không phải hỏi instance khác. Nhờ vậy hệ thống chạy được nhiều instance sau Nginx (B4).
- Refresh token chỉ được lưu trong CSDL dưới dạng bản băm.

### A2. Gắn token vào Swagger

**Thao tác:**
1. Bấm nút **Authorize** (ổ khóa, góc trên bên phải).
2. Ở ô **bearerAuth**: nếu có nút **Logout**, bấm Logout trước.
3. Dán token, không gõ thêm chữ `Bearer`.
4. Bấm **Authorize**, rồi **Close**.

**Kết quả:** từ giờ, khung *Curl* của mọi request đều có dòng `Authorization: Bearer eyJ...`.

**Ý nghĩa:**
- Swagger tự gắn header này vào mỗi request.
- Phía server, việc xác thực chỉ làm **một lần ở filter**, trước khi vào controller. Các endpoint không lặp lại việc kiểm tra.

### A3. Tạo sơ đồ

**Thao tác:**
1. Mở **Diagrams** → `POST /api/v1/diagrams` → **Try it out**.
2. Bấm Ctrl+A, xóa, rồi dán:
   ```json
   {"title": "Demo Shop ERD", "diagramType": "ERD"}
   ```
3. Bấm **Execute** **một lần**.
4. Copy trường `"id"` sang Notepad: đây là **ID-SƠ-ĐỒ**.

**Kết quả:** **201**, `"version": 1`, `"isPublic": false`, `data` là `{"nodes": [], "edges": []}`.

**Ý nghĩa:**
- Đúng luật của đặc tả: sơ đồ mới thuộc người tạo, mặc định riêng tư, dữ liệu rỗng.
- Server **kiểm tra đầu vào** trước khi ghi. Nếu đặt ngược `title` và `diagramType`, server trả 400 `diagramType: must match "UML|ERD"`.

### A4. Thêm 2 bảng và 1 quan hệ

**Thao tác:**
1. Mở **Collaboration** → `PATCH /api/v1/diagrams/{id}/content` → **Try it out**.
2. Ô **id**: dán ID-SƠ-ĐỒ thật.
3. Trong *Request body*, bấm Ctrl+A, xóa ví dụ mẫu, rồi dán:
   ```json
   {"baseVersion": 1, "ops": [
     {"op": "node.add", "node": {"id": "n1", "label": "User", "x": 40, "y": 60}},
     {"op": "node.add", "node": {"id": "n2", "label": "Order", "x": 320, "y": 60}},
     {"op": "edge.add", "edge": {"id": "e1", "source": "n1", "target": "n2", "label": "1..*"}}]}
   ```
4. Bấm **Execute**.

**Kết quả:** **200**, `{"version": 2, "applied": [0,1,2], "rejected": []}`.

**Ý nghĩa:** đây là cách sửa của B8. Client gửi **thao tác** ("thêm bảng User") thay vì gửi lại cả sơ đồ. Server làm mọi việc trong một transaction:
1. khóa dòng sơ đồ;
2. áp thao tác lên bản mới nhất;
3. ghi sơ đồ (version + 1) cùng với nhật ký thao tác `diagram_ops`.

Sau khi commit, server phát sự kiện qua WebSocket cho những người đang mở sơ đồ.

---

## 5. Phần B: trên sân khấu

Làm theo thứ tự slide.

### 5.1. B2: mở lại sơ đồ chưa đổi thì không phải tải lại

Làm sau slide B2–B3.

**Thao tác:**
1. Mở **Diagrams** → `GET /api/v1/diagrams/{id}` → **Try it out**.
2. Ô **id**: ID-SƠ-ĐỒ. Bấm **Execute**.
3. Trong *Response headers*, chỉ vào dòng `etag: W/"2"`.
4. Ô **If-None-Match**: gõ `W/"2"`. Bấm **Execute** lần nữa.

**Kết quả:** lần 1 được **200** kèm toàn bộ sơ đồ; lần 2 được **304**, body trống.

**Ý nghĩa:**
- Lần đọc đầu, sơ đồ được đọc qua **cache hai tầng**: Caffeine trong từng instance, Redis dùng chung giữa hai instance. Những lần đọc sau thường không phải hỏi PostgreSQL.
- ETag chính là version của sơ đồ. Client gửi lại ETag mình đang có. Nếu chưa ai sửa, server trả 304 không kèm body, nên **không gửi lại sơ đồ** (có thể tới 2 MB).
- Server vẫn **kiểm tra quyền trước** khi trả 304: người không có quyền không bao giờ nhận được 304.

**Nói:** "Trên Kaggle, cache làm số câu SQL mỗi request giảm 42%. Còn 304 giúp client mở lại sơ đồ mà không tải lại nội dung."

### 5.2. B3: link bị thu hồi phải chết ngay

**Thao tác:**
1. Tạo link chia sẻ:
   - Mở **Diagram Sharing** → `POST /api/v1/diagrams/{id}/shares`. Ô **id**: ID-SƠ-ĐỒ.
   - Body:
     ```json
     {"role": "view"}
     ```
   - Bấm **Execute**. Copy `"id"` (đây là **ID-LINK**) và `"shareToken"` (đây là **TOKEN-LINK**).
2. Mở link: **Public Sharing** → `GET /api/v1/shares/{token}`. Ô **token**: TOKEN-LINK. Bấm **Execute**.
3. Thu hồi link: **Diagram Sharing** → `DELETE /api/v1/diagrams/{id}/shares/{share_id}`. Ô **id**: ID-SƠ-ĐỒ, ô **share_id**: ID-LINK. Bấm **Execute**.
4. Quay lại bước 2 và bấm **Execute** thêm 2-3 lần.

**Kết quả:**
- Bước 1: **201**.
- Bước 2: **200**, `"role": "view"`. Ai có link cũng xem được, không cần đăng nhập.
- Bước 3: **204**.
- Bước 4: **404** `Share token does not exist or has been revoked`, ở mọi lần bấm.

**Ý nghĩa:**
- Kết quả tra token được **cache trên Redis** cho nhanh. Khóa cache là SHA-256 của token chứ không phải token gốc.
- Cache dễ làm một link đã thu hồi vẫn sống thêm một lúc. Hệ thống tránh điều đó theo ba bước: khi thu hồi, **đánh dấu "đang đổi" trên Redis trước**, rồi mới xóa trong CSDL, rồi xóa cache sau commit.
- Có 2 instance, mỗi lần bấm có thể rơi vào instance khác, nhưng lần nào cũng 404 ngay.

**Nói:** "Có cache nhưng thu hồi vẫn có hiệu lực ngay từ request đầu tiên, trên mọi instance. Nếu Redis lỗi, thao tác thu hồi trả 503 thay vì để link có hiệu lực trễ."

### 5.3. B4: tắt một instance mà dịch vụ không gián đoạn

Làm sau slide B4.

**PowerShell dùng để làm gì:** vòng lặp đóng vai **một người dùng liên tục dùng hệ thống**.
- Cứ 0,3 giây, nó gửi một request tới Nginx: `/api/v1/diagrams/public`, danh sách sơ đồ công khai. Đây là một API thật, chỉ đọc dữ liệu, không cần đăng nhập.
- Mỗi lần, nó in **giờ và mã HTTP** ra màn hình.
- Khán giả nhìn dòng chữ chạy là thấy ngay dịch vụ có bị gián đoạn hay không: còn `200` là người dùng vẫn được phục vụ; một dòng `502` hay lỗi kết nối sẽ hiện ngay.

**Thao tác:**
1. Mở **PowerShell**, dán lệnh sau rồi Enter:
   ```powershell
   while ($true) { try { $c=(Invoke-WebRequest http://localhost:8080/api/v1/diagrams/public -UseBasicParsing).StatusCode } catch { $c=[int]$_.Exception.Response.StatusCode }; "{0:HH:mm:ss}  {1}" -f (Get-Date),$c; Start-Sleep -Milliseconds 300 }
   ```
2. Xếp PowerShell và Docker Desktop cạnh nhau. Trong Docker Desktop, vào **Containers** → mở nhóm **diagramio** → ở dòng **diagramio-app-1**, bấm **■ Stop**.
3. Nhìn PowerShell: vẫn `200` đều.
4. Bấm vào tên **diagramio-app-1** → tab **Logs** → chỉ vào dòng `Graceful shutdown complete`.
5. Bấm **▶ Start** để bật lại app-1. Trong PowerShell, nhấn **Ctrl+C** để dừng vòng lặp.

**Kết quả:** không có dòng nào khác `200`. Khi chạy thử trên máy dev: 133/133 request thành công.

**Ý nghĩa:**
- Bấm Stop là gửi tín hiệu tắt (SIGTERM) cho app-1, và app-1 **tắt êm**: báo "không nhận thêm", làm nốt các request đang dở, rồi mới tắt.
- Trong lúc đó, Nginx chuyển request sang app-2.
- Pha 1 chỉ có một tiến trình: tắt nó là ngừng dịch vụ.
- Pha 2 có nhiều instance, và các instance không giữ trạng thái phiên (JWT, cache dùng chung trên Redis). Vì vậy instance nào cũng phục vụ được bất kỳ ai.

**Tùy chọn, chết đột ngột:**
- Mở PowerShell thứ hai, gõ `docker kill diagramio-app-2`.
- Vòng request vẫn `200`, vì Nginx tự gửi lại các request đọc sang instance còn sống.
- App-2 sẽ **không tự bật lại**: bấm **▶ Start** trong Docker Desktop.

**Nói:** "Trên Kaggle, ở tải 400 request mỗi giây, giết một instance chỉ làm mất 1-2 POST đang chạy dở trong khoảng 48.000 request. Nginx không gửi lại POST để tránh tạo trùng dữ liệu. Hệ thống ổn định lại sau 1-4 giây."

### 5.4. B8: hai người sửa cùng lúc không còn 409

Làm sau slide B8. Các body bên dưới chỉ đúng khi sơ đồ đang ở **version 2**. Nếu đã tập trên sơ đồ này rồi, hãy tạo sơ đồ mới (A3, A4).

**Thao tác:**
1. **Người A** đổi tên bảng User:
   - Mở **Collaboration** → `PATCH /api/v1/diagrams/{id}/content`. Ô **id**: ID-SƠ-ĐỒ.
   - Body:
     ```json
     {"baseVersion": 2, "ops": [{"op": "node.update", "id": "n1", "set": {"label": "Customer"}}]}
     ```
   - Bấm **Execute**: được **200**, `"version": 3`.
2. **Người B** kéo bảng Order xuống, **vẫn với `baseVersion: 2`**:
   - Cùng endpoint, body:
     ```json
     {"baseVersion": 2, "ops": [{"op": "node.update", "id": "n2", "set": {"y": 200}}]}
     ```
   - Bấm **Execute**: được **200**, `"version": 4`.
3. Đối chứng với cách của pha 1:
   - Mở **Diagrams** → `PUT /api/v1/diagrams/{id}`. Ô **id**: ID-SƠ-ĐỒ.
   - Body:
     ```json
     {"title": "Demo Shop ERD", "diagramType": "ERD", "version": 2, "data": {"nodes": [], "edges": []}}
     ```
   - Bấm **Execute**: được **409** `Diagram version conflict: requested 2, current 4`.

**Ý nghĩa:**
- **Kịch bản:** A và B cùng mở sơ đồ khi nó ở version 2. A lưu trước, sơ đồ lên version 3. B vẫn gửi kèm thông tin "tôi đang thấy version 2".
- **Cách cũ (PUT cả sơ đồ):** server chỉ biết "version của bạn cũ rồi", nên trả 409, buộc B tải lại và sửa lại. Cơ chế này chống ghi đè đúng, nhưng quá thô: A và B sửa hai bảng khác nhau mà B vẫn bị chặn.
- **Cách mới (PATCH thao tác):** thao tác trên hai phần tử khác nhau không đụng nhau, nên server áp thao tác của B lên bản mới nhất. Kết quả có cả hai thay đổi.
- Chỉ khi hai người sửa **cùng một phần tử** thì mới phải chọn bên thắng.

**Nói:** "Trên Kaggle, với 20 người cùng sửa một sơ đồ, cách cũ có 88,3% lần lưu bị 409, cách mới 0%. Mỗi lần sửa gửi 117 byte thay vì khoảng 417 KB, và thay đổi tới người khác qua WebSocket trong 47-68 ms (p95)."

### 5.5. B5: chống dò mật khẩu

Làm sau slide B5.

**Thao tác:**
1. Mở **Auth** → `POST /api/v1/auth/login`. Body:
   ```json
   {"email": "hacker-demo1@example.com", "password": "sai-mat-khau"}
   ```
2. Bấm **Execute 6 lần** liên tiếp, đọc to mã trạng thái sau mỗi lần.
3. Ngay sau đó, **đăng nhập lại** bằng `uet@gmail.com` và Authorize lại (A1, A2), vì token cũ sắp hết 15 phút.

**Kết quả:**
- Lần 1 đến 5: **401** `Invalid email or password`.
- Lần 6: **429** `Too many failed login attempts for this account, try again later`, kèm header `retry-after: 180`.

**Ý nghĩa:**
- Mỗi email có một "xô lượt thử", lưu trên Redis nên **dùng chung cho cả hai instance**. Kẻ tấn công không lách được bằng cách gửi request vào instance khác.
- Sau 5 lần sai, mỗi 3 phút chỉ được thử thêm một lần. Lần bị chặn trả 429 **trước khi băm mật khẩu**, nên không tốn CPU cho BCrypt.
- Email này **không tồn tại**, mà vẫn bị đếm y như email thật. Nhờ vậy kẻ tấn công không dò ra được email nào có tài khoản.
- Ngoài ra còn hai lớp bảo vệ nữa:
  - giới hạn theo địa chỉ: 20 lần mỗi phút;
  - trần số phép băm chạy cùng lúc: quá trần thì trả 503, để bão đăng nhập không ăn hết CPU của các API khác.

**Nói:** "Trên Kaggle, khi có bão 100 lần đăng nhập mỗi giây, p95 các API khác lên 10,5 giây nếu không có B5. Có B5 thì chỉ còn 31 ms, và mỗi tài khoản chỉ bị thử sai đúng 5 lần."

> ⚠ Mỗi lần tập, đổi sang email khác: `hacker-demo2@example.com`, `hacker-demo3@example.com`, ... Email đã bị khóa phải chờ thêm 3 phút cho mỗi lần thử.

### 5.6. B6: xuất PNG qua hàng đợi

Làm sau slide B6, và sau demo B8: ảnh sẽ có cả thay đổi của A và B.

**Thao tác:**
1. Tạo job xuất file:
   - Mở **Export** → `POST /api/v1/diagrams/{id}/exports`. Ô **id**: ID-SƠ-ĐỒ.
   - Body:
     ```json
     {"format": "png"}
     ```
   - Bấm **Execute**. Chỉ vào hai header `location` và `retry-after: 1`.
   - Copy trường `"id"`: đây là **ID-JOB**.
2. Xem trạng thái: **Export** → `GET /api/v1/exports/{jobId}`. Ô **jobId**: ID-JOB. Bấm **Execute**.
3. Tải file: **Export** → `GET /api/v1/exports/{jobId}/file`. Ô **jobId**: ID-JOB. Bấm **Execute** → bấm **Download file** → mở ảnh.

**Kết quả:**
- Bước 1: **202**, `"status": "queued"`.
- Bước 2: `"status": "done"`, `"renderedVersion": 4`.
- Bước 3: ảnh PNG có bảng **Customer** và bảng **Order** (đã kéo xuống), nối bằng mũi tên `1..*`.

**Ý nghĩa:**
- **202 nghĩa là "đã nhận việc", chưa phải "đã xong".** API chỉ ghi một job vào hàng đợi trên PostgreSQL rồi trả lời ngay.
- Nội dung sơ đồ được chép ngay trong CSDL lúc tạo job, nên file đúng như lúc yêu cầu (`renderedVersion: 4`).
- **worker-1**, một container riêng không nhận request web, lấy job, vẽ PNG rồi lưu lại. Client hỏi trạng thái rồi tải file.
- Vẽ ảnh tốn CPU và bộ nhớ, nên việc này được tách khỏi API: một đợt xuất lớn không làm API chậm hay sập.
- Nếu worker chết giữa chừng, job hết hạn giữ việc và được worker khác làm lại, không mất job.
- Ảnh có cả thay đổi của A và B, đúng kết quả của demo B8.

**Nói:** "Trên Kaggle, vẽ 30 PNG lớn ngay trong request làm API hết bộ nhớ, chỉ 20/30 file xong. Qua hàng đợi thì xong 30/30, và p95 các API khác là 18 ms thay vì 238 ms."

---

## 6. Sau buổi trình bày

Chạy lệnh sau trong terminal ở thư mục repo:

```
docker compose -f docker-compose.yml -f docker-compose.scale.yml down -v
```

Lệnh này tắt và xóa cả 6 container, cùng toàn bộ dữ liệu demo, kể cả tài khoản `uet@gmail.com`. Lần chạy sau phải đăng ký lại tài khoản (mục 2, bước 4).

## 7. Gặp lỗi thì xem bảng này

| Thấy gì | Nguyên nhân | Cách sửa |
|---|---|---|
| 409 `requested 41, current 1` (hoặc thấy `tab-9f2a`, `n7` trong Curl) | Bấm Execute khi body vẫn là ví dụ mẫu của Swagger | Ctrl+A, xóa, dán đúng body trong tài liệu này |
| Kết quả "lạ" như `node n9 does not exist`, `"version": 42` | Đang đọc phần *Responses*, đó là tài liệu mẫu | Đọc khung *Server response* ngay dưới *Request URL* |
| 401 `Invalid email or password` | Gõ sai email hoặc mật khẩu | Copy lại body ở A1 |
| 401 `Authentication required` | Token sai hoặc đã hết 15 phút | Xem dòng `Authorization` trong khung *Curl*, làm lại A1 và A2 |
| `For 'id': Value must be a Guid` | Ô id đang chứa chữ, không phải mã | Dán ID-SƠ-ĐỒ thật từ Notepad |
| 400 `diagramType: must match "UML\|ERD"` | Đặt ngược `title` và `diagramType` | Ctrl+A, xóa, dán lại body ở A3 |
| 409 ở PATCH của người A | Sơ đồ đã qua version 2 vì đã tập trên nó | Tạo sơ đồ mới (A3, A4) |
| Không ra 304 | Ô If-None-Match chưa đúng | Gõ đúng `W/"2"`, kể cả `W/` và hai dấu ngoặc kép |
| 429 ngay từ lần đăng nhập sai đầu tiên | Email `hacker-demo` này đã bị khóa từ lần tập trước | Đổi sang email khác |
| Job vẫn `queued` | Container worker-1 không chạy | Bấm **▶ Start** ở worker-1 trong Docker Desktop |
| Swagger không mở được | App chưa khởi động xong, hoặc Docker Desktop đang tắt | Chờ thêm 30 giây; kiểm tra 6 container đều *Running* |

---

## 8. Bản demo ngắn (khoảng 6 phút)

Bốn demo chạy liền một mạch trên **một sơ đồ**, kể theo một câu chuyện:

1. hai người cùng sửa;
2. xuất sơ đồ ra ảnh;
3. một server chết mà người dùng không thấy;
4. kẻ dò mật khẩu bị chặn.

**Những phần bỏ đi:**
- **B2 (304) và B3 (thu hồi link).** Lợi ích của chúng nằm bên trong hệ thống: nhanh hơn khi tải nặng, và cache không làm link đã thu hồi sống thêm. Trên màn hình, kết quả nhìn giống hệt một hệ thống không có cache. Nói bằng số trên slide.
- **`docker kill`, tab Logs, bước đăng nhập lại sau B5.** Thêm thao tác mà không thêm gì đáng kể.

### 8.1. Chuẩn bị

Làm trước khi lên, không trình bày.

Demo dùng **hai tab Swagger**: tab 1 là người A (chủ sơ đồ), tab 2 là người B. Mọi ô được điền sẵn, nên lên sân khấu gần như chỉ còn bấm **Execute**.

| Tab 1 (người A) | Tab 2 (người B) |
|---|---|
| PATCH với body của A | PATCH với body của B |
| PUT (đối chứng cách pha 1) | Login với email hacker |
| POST exports, GET trạng thái job, GET file | |

**Bước 1. Bật hệ thống.**
- Làm theo mục 2: bật stack, đăng ký tài khoản nếu chưa có.
- Mở `http://localhost:8080/swagger-ui.html`: đây là **tab 1**.

**Bước 2. Đăng nhập (tab 1).**
- **Thao tác:**
  1. Mở **Auth** → `POST /api/v1/auth/login` → **Try it out**.
  2. Bấm Ctrl+A, xóa, rồi dán:
     ```json
     {"email": "uet@gmail.com", "password": "uet123456"}
     ```
  3. Bấm **Execute**. Copy `accessToken` (bắt đầu bằng `eyJ`) sang Notepad.
  4. Bấm **Authorize** → ô **bearerAuth** → dán token → **Authorize** → **Close**.
- **Ý nghĩa:** từ giờ Swagger gửi request với tư cách chủ sơ đồ.
- **Lưu ý:** token chỉ sống 15 phút, nên làm bước này **sát giờ demo**.

**Bước 3. Tạo sơ đồ (tab 1).**
- **Thao tác:**
  1. Mở **Diagrams** → `POST /api/v1/diagrams` → **Try it out**.
  2. Bấm Ctrl+A, xóa, rồi dán:
     ```json
     {"title": "Demo Shop ERD", "diagramType": "ERD"}
     ```
  3. Bấm **Execute** một lần.
  4. Copy `"id"` sang Notepad: đây là **ID-SƠ-ĐỒ**.
- **Kết quả:** **201**, `"version": 1`.

**Bước 4. Vẽ sẵn 2 bảng (tab 1).**
- **Thao tác:**
  1. Mở **Collaboration** → `PATCH /api/v1/diagrams/{id}/content` → **Try it out**.
  2. Ô **id**: ID-SƠ-ĐỒ.
  3. Bấm Ctrl+A, xóa, rồi dán:
     ```json
     {"baseVersion": 1, "ops": [
       {"op": "node.add", "node": {"id": "n1", "label": "User", "x": 40, "y": 60}},
       {"op": "node.add", "node": {"id": "n2", "label": "Order", "x": 320, "y": 60}},
       {"op": "edge.add", "edge": {"id": "e1", "source": "n1", "target": "n2", "label": "1..*"}}]}
     ```
  4. Bấm **Execute**.
- **Kết quả:** **200**, `"version": 2`.
- **Ý nghĩa:** sơ đồ có bảng User (`n1`), bảng Order (`n2`) và quan hệ `1..*` (`e1`), đang ở version 2. Đây là điểm xuất phát chung của A và B.

**Bước 5. Điền sẵn tab 1, KHÔNG bấm Execute.**
1. Ngay ô PATCH vừa dùng: bấm Ctrl+A, xóa, dán body của **người A**:
   ```json
   {"baseVersion": 2, "ops": [{"op": "node.update", "id": "n1", "set": {"label": "Customer"}}]}
   ```
2. Mở **Diagrams** → `PUT /api/v1/diagrams/{id}` → **Try it out**. Ô **id**: ID-SƠ-ĐỒ. Body:
   ```json
   {"title": "Demo Shop ERD", "diagramType": "ERD", "version": 2, "data": {"nodes": [], "edges": []}}
   ```
3. Mở **Export** → `POST /api/v1/diagrams/{id}/exports` → **Try it out**. Ô **id**: ID-SƠ-ĐỒ. Body:
   ```json
   {"format": "png"}
   ```
4. Mở **Export** → `GET /api/v1/exports/{jobId}` → **Try it out**. Ô **jobId** để trống, sẽ điền lúc demo.
5. Mở **Export** → `GET /api/v1/exports/{jobId}/file` → **Try it out**. Ô **jobId** cũng để trống.

> ⚠ **Không bấm Execute ở PUT khi đang chuẩn bị.** Lúc này sơ đồ đang ở version 2, nên PUT sẽ **thành công** và xóa trắng sơ đồ. Nếu lỡ bấm Execute ở PUT hoặc ở PATCH của A hay B, hãy làm lại từ bước 3 với một sơ đồ mới.

**Bước 6. Mở tab 2 (người B).**
1. Mở một tab trình duyệt mới, vào lại `http://localhost:8080/swagger-ui.html`.
2. Bấm **Authorize**, dán **cùng token** từ Notepad. Swagger không chia sẻ token giữa các tab.
3. Mở **Collaboration** → `PATCH /api/v1/diagrams/{id}/content` → **Try it out**. Ô **id**: ID-SƠ-ĐỒ. Body của **người B**:
   ```json
   {"baseVersion": 2, "ops": [{"op": "node.update", "id": "n2", "set": {"y": 200}}]}
   ```
4. Mở **Auth** → `POST /api/v1/auth/login` → **Try it out**. Body:
   ```json
   {"email": "hacker-demo1@example.com", "password": "sai-mat-khau"}
   ```

**Bước 7. Xếp màn hình.**
- **Docker Desktop:** vào **Containers**, mở sẵn nhóm **diagramio**.
- **PowerShell:** mở sẵn một cửa sổ. Để vòng lặp ở mục 8.2, demo 3 trong Notepad, lúc demo mới copy và dán.

### 8.2. Trên sân khấu

#### Demo 1. B8: hai người sửa cùng lúc (2 phút)

**Mở đầu:** "A và B cùng mở sơ đồ này khi nó ở version 2, có bảng User và bảng Order. Cả hai sửa cùng lúc."

**Thao tác và kết quả:**

1. **Tab 1** → PATCH (body của A: đổi tên User thành Customer) → **Execute**.
   - Kết quả ở *Server response*: **200**, `{"version": 3, "applied": [0], "rejected": []}`.
   - Nói: "A lưu trước, sơ đồ lên version 3."
2. **Tab 2** → PATCH (body của B: kéo Order xuống, vẫn `baseVersion` 2) → **Execute**.
   - Kết quả: **200**, `"version": 4`.
   - Nói: "B chưa biết A vừa lưu, vẫn gửi 'tôi đang thấy version 2'. Server vẫn nhận, vì A sửa bảng User còn B sửa bảng Order, hai thay đổi không đụng nhau."
3. **Tab 1** → PUT (gửi cả sơ đồ, `version` 2) → **Execute**.
   - Kết quả: **409** `Diagram version conflict: requested 2, current 4`.
   - Nói: "Đây là cách của pha 1: gửi lại cả sơ đồ. Server chỉ biết version 2 đã cũ nên từ chối, người dùng phải tải lại và sửa lại từ đầu."

**Ý nghĩa:**
- PATCH gửi **thao tác** ("đổi tên bảng n1") chứ không gửi cả sơ đồ.
- Server làm mọi việc trong một transaction: khóa dòng sơ đồ, áp thao tác lên bản mới nhất, ghi version mới cùng nhật ký thao tác. Sau đó server báo cho người đang mở sơ đồ qua WebSocket.
- Thao tác trên các phần tử khác nhau không xung đột, nên không còn 409 oan.
- PUT vẫn giữ khóa lạc quan: không bao giờ ghi đè mất thay đổi của người khác.

**Số Kaggle:** với 20 người cùng sửa một sơ đồ, tỉ lệ lần lưu bị 409 giảm từ 88,3% xuống 0%. Mỗi lần sửa gửi 117 byte thay vì khoảng 417 KB. Thay đổi tới người khác trong 47-68 ms (p95).

#### Demo 2. B6: xuất ảnh (1,5 phút)

**Mở đầu:** "Giờ xuất sơ đồ vừa sửa ra PNG."

**Thao tác và kết quả:**

1. **Tab 1** → POST exports → **Execute**.
   - Kết quả: **202**, `"status": "queued"`. *Response headers* có `location` (đường dẫn tới job) và `retry-after: 1`.
   - Copy `"id"`: đây là **ID-JOB**.
   - Nói: "202 là 'đã nhận việc'. API không vẽ ảnh, nó chỉ ghi một job vào hàng đợi rồi trả lời ngay."
2. `GET /api/v1/exports/{jobId}` → dán ID-JOB → **Execute**.
   - Kết quả: `"status": "done"`, `"renderedVersion": 4`. Nếu còn `queued` hoặc `running`, chờ 1 giây rồi bấm Execute lại.
   - Nói: "Worker, một tiến trình riêng, đã lấy job và vẽ xong. `renderedVersion` 4 là bản có thay đổi của cả A và B."
3. `GET /api/v1/exports/{jobId}/file` → dán ID-JOB → **Execute** → bấm **Download file** → mở ảnh.
   - Kết quả: ảnh PNG có bảng **Customer** và bảng **Order** (nằm thấp hơn), nối bằng mũi tên `1..*`.

**Ý nghĩa:**
- Vẽ ảnh tốn CPU và bộ nhớ. Tách việc này sang worker giúp API không chậm hay sập khi nhiều người xuất cùng lúc.
- Nội dung sơ đồ được chép vào job ngay trong CSDL lúc yêu cầu. Vì vậy ảnh đúng với lúc bấm, dù sau đó có người sửa tiếp.
- Nếu worker chết giữa chừng, job được làm lại, không bị mất.

**Số Kaggle:** vẽ 30 PNG lớn ngay trong request thì API hết bộ nhớ, chỉ 20/30 file xong. Qua hàng đợi thì xong 30/30, và p95 các API khác là 18 ms thay vì 238 ms.

#### Demo 3. B4: tắt một server (1,5 phút)

**Mở đầu:** "Hệ thống đang chạy 2 bản API phía sau Nginx. Giờ tôi tắt một bản."

**PowerShell dùng để làm gì:** vòng lặp đóng vai **một người dùng liên tục dùng hệ thống**.
- Cứ 0,3 giây, nó gọi API danh sách sơ đồ công khai qua Nginx, rồi in giờ và mã HTTP.
- Còn `200` là người dùng vẫn được phục vụ. Một dòng `502` hay lỗi kết nối sẽ hiện ngay.

**Thao tác và kết quả:**

1. Dán vào PowerShell rồi Enter:
   ```powershell
   while ($true) { try { $c=(Invoke-WebRequest http://localhost:8080/api/v1/diagrams/public -UseBasicParsing).StatusCode } catch { $c=[int]$_.Exception.Response.StatusCode }; "{0:HH:mm:ss}  {1}" -f (Get-Date),$c; Start-Sleep -Milliseconds 300 }
   ```
   Kết quả: các dòng `HH:mm:ss  200` chạy liên tục.
2. Trong Docker Desktop, ở dòng **diagramio-app-1**, bấm **■ Stop**.
   - Kết quả: PowerShell vẫn `200`, không có dòng nào khác. Sau vài giây, app-1 chuyển sang *Exited*.
   - Nói: "app-1 đã tắt, người dùng vẫn được phục vụ."
3. Bấm **▶ Start** để bật lại app-1. Trong PowerShell, nhấn **Ctrl+C** để dừng vòng lặp.

**Ý nghĩa:**
- Bấm Stop là gửi tín hiệu tắt (SIGTERM). App-1 tắt êm: ngừng nhận request mới, làm nốt request đang dở, rồi mới tắt. Nginx chuyển request sang app-2.
- Các instance không giữ trạng thái: JWT tự kiểm tra được, cache dùng chung trên Redis. Vì vậy instance nào cũng phục vụ được bất kỳ ai.
- Pha 1 chỉ có một tiến trình: tắt nó là sập dịch vụ.

**Số Kaggle:** ở tải 400 request mỗi giây, giết một instance chỉ làm mất 1-2 POST đang chạy dở trong khoảng 48.000 request. Hệ thống ổn định lại sau 1-4 giây.

#### Demo 4. B5: chống dò mật khẩu (1 phút)

**Mở đầu:** "Cuối cùng, một kẻ xấu đoán mật khẩu."

**Thao tác:** **Tab 2** → login (body hacker) → bấm **Execute 6 lần**, đọc to mã trạng thái sau mỗi lần.

**Kết quả:**
- Lần 1 đến 5: **401** `Invalid email or password`.
- Lần 6: **429** `Too many failed login attempts for this account, try again later`, kèm header `retry-after: 180`.

**Nói:** "Sai 5 lần là bị chặn. Từ giờ, mỗi 3 phút kẻ đó chỉ được thử thêm một lần."

**Ý nghĩa:**
- Bộ đếm theo email nằm trên Redis, dùng chung cho cả hai instance. Gửi request vào instance khác cũng không lách được.
- Lần bị chặn trả 429 trước khi băm mật khẩu, nên không tốn CPU.
- Email không tồn tại vẫn bị đếm như email thật, nên kẻ tấn công không dò ra được email nào có tài khoản.

**Số Kaggle:** khi có bão 100 lần đăng nhập mỗi giây, p95 các API khác là 10,5 giây nếu không có B5, và 31 ms khi có B5.

**Kết:** "Vậy là một vòng: hai người cùng sửa không xung đột, xuất ảnh không làm chậm API, server chết mà người dùng không biết, và kẻ dò mật khẩu bị chặn."

### 8.3. Lỗi hay gặp ở bản ngắn

| Thấy gì | Nguyên nhân | Cách sửa |
|---|---|---|
| 409 ở PATCH của A | Sơ đồ không còn ở version 2, vì đã lỡ bấm Execute khi chuẩn bị | Tạo sơ đồ mới (bước 3, 4), điền lại ID-SƠ-ĐỒ ở mọi ô |
| PUT ra 200 thay vì 409 | Đã bấm PUT trước hai PATCH, sơ đồ bị xóa trắng | Tạo sơ đồ mới, chuẩn bị lại |
| 401 `Authentication required` | Token đã quá 15 phút | Login lại ở tab 1, Authorize lại ở **cả hai** tab |
| Login hacker bị 429 ngay lần đầu | Email đã bị khóa từ lần tập trước | Đổi số: `hacker-demo2@example.com`, ... |
| Job vẫn `queued` | Container worker-1 không chạy | Bấm **▶ Start** ở worker-1 trong Docker Desktop |
