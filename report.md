# DIAGRAMIO – CẢI TIẾN KIẾN TRÚC PHẦN MỀM

**Nhóm 16 | Pha 2**

> Mục tiêu: hệ thống không chỉ chạy đúng chức năng mà còn phục vụ nhanh, chịu được sự cố, bảo vệ quyền truy cập và hỗ trợ nhiều người cùng chỉnh sửa sơ đồ.

## 1. Kết quả nổi bật

| Vấn đề | Trước cải tiến | Sau cải tiến |
|---|---:|---:|
| B1 – Sức chứa tải đọc hỗn hợp (đo riêng) | 200 req/s | **800 req/s** |
| B8 – Xung đột khi 20 người sửa cùng sơ đồ | 88,3% lượt ghi trả 409 | **0%** |
| B5 – P95 API sơ đồ khi tải đăng nhập tăng đột biến | 10.478 ms | **31,3 ms** |
| B6 – Số file xuất thành công qua hai lượt đo | 41/60 | **60/60** |
| B4 – Một API bị dừng đột ngột | Pha 1 chỉ có một API, mất đường vào theo cấu hình | **Ổn định lại trong 1–4 giây**, 1 và 2 lỗi POST 5xx trong hai lượt |

Các hàng trên thuộc **những phép đo riêng**, không phải một lần chạy duy nhất. Kết quả toàn hệ thống ở mục 10. Không phải mọi mục tiêu đều đạt: mở rộng thông lượng trên một máy, giới hạn độ trễ khi có tải nặng và tiết kiệm dung lượng lịch sử vẫn còn hạn chế.

**Mục lục:** [Kiến trúc](#2-kiến-trúc-trước-và-sau) · [B1](#3-b1--tối-ưu-truy-cập-cơ-sở-dữ-liệu) · [B2–B3](#4-b2b3--cache-và-quyền-truy-cập) · [B4](#5-b4--duy-trì-phục-vụ-khi-api-gặp-sự-cố) · [B8](#6-b8--cộng-tác-chỉnh-sửa-sơ-đồ) · [B5](#7-b5--bảo-vệ-hệ-thống-khi-tải-đăng-nhập-tăng) · [B6](#8-b6--xuất-sơ-đồ-bất-đồng-bộ) · [B7](#9-b7--tối-ưu-dung-lượng-lịch-sử) · [Kết quả tổng hợp](#10-kết-quả-toàn-hệ-thống) · [Phương pháp đo](#11-phương-pháp-kiểm-thử) · [Kết luận](#12-kết-luận) · [Demo](#phụ-lục--demo-và-phản-biện)

## 2. Kiến trúc trước và sau

DiagramIO là backend REST phục vụ sơ đồ UML và ERD. Mỗi sơ đồ chứa JSON gồm node và edge (tối đa 2 MB). Người dùng có thể tạo, sửa, chia sẻ quyền xem/sửa, lưu và khôi phục phiên bản. Pha 2 bổ sung xuất sơ đồ và cộng tác theo thao tác. Giao diện canvas không thuộc phạm vi bàn giao; nhóm kiểm chứng bằng API, Swagger UI và k6.

### Pha 1: một ứng dụng phân tầng

```mermaid
flowchart LR
 C[Client] --> A
 subgraph APP[Spring Boot - một tiến trình]
 A[API và xác thực] --> B[Nghiệp vụ]
 B --> R[Repository]
 R --> I[Adapter JPA]
 end
 I --> D[(PostgreSQL)]
```

Pha 1 đã có xác thực JWT/link chia sẻ, kiểm quyền, transaction và optimistic locking (kiểm tra phiên bản trước khi ghi). Tuy nhiên, nhiều truy vấn lấy cả JSON dù chỉ cần metadata; một API duy nhất là điểm lỗi; hai chỉnh sửa độc lập vẫn có thể xung đột vì cùng kiểm tra version toàn sơ đồ.

### Pha 2: giữ kiến trúc phân tầng, bổ sung các thành phần phù hợp

```mermaid
flowchart LR
 C[Client REST / WebSocket] <--> N[Nginx]
 N <--> A[API A]
 N <--> B[API B / C]
 A <--> R[(Redis)]
 B <--> R
 A <--> P[(PostgreSQL)]
 B <--> P
 W[Worker xuất sơ đồ] <--> P
```

| Thành phần | Trách nhiệm |
|---|---|
| Nginx | Phân phối request, chuyển sang API còn hoạt động khi phù hợp |
| API | Xác thực, kiểm quyền, thực hiện nghiệp vụ; mỗi instance có cache cục bộ |
| Redis | Cache chung, bộ đếm giới hạn request, truyền thông báo giữa API |
| PostgreSQL | Nguồn dữ liệu chính thức: sơ đồ, quyền, lịch sử, thao tác và job export |
| Worker | Nhận job export và tạo file ngoài tiến trình HTTP |

**Không phải microservices:** các API là bản sao của cùng ứng dụng, dùng chung domain và database. Worker dùng cùng artifact với profile riêng. Đây là kiến trúc monolith phân tầng được mở rộng bằng nhiều instance và xử lý bất đồng bộ.

[Bản pha 1](https://github.com/vietsosad/DiagramIO_16/tree/v1.0-phase1) · [Kiến trúc pha 2](docs/pha-2/kien-truc.md) · [Compose nhiều instance](docker-compose.scale.yml) · [Luồng nghiệp vụ](docs/luong-nghiep-vu.md)

## 3. B1 – Tối ưu truy cập cơ sở dữ liệu

**Vấn đề.** Khi mở danh sách 20 sơ đồ cỡ 50 KB, API chỉ cần thông tin như tên, ID và quyền nhưng pha 1 chuyển khoảng **1,16 MB** từ database lên ứng dụng. Ngoài ra, lưu/khôi phục phiên bản phải chuyển nội dung qua ứng dụng rồi ghi lại vào database. Truy vấn đếm sơ đồ công khai chiếm 46% thời gian CSDL trong phép đo M0.

```mermaid
flowchart TD
 subgraph BEFORE[Trước]
 A[API yêu cầu danh sách] --> B[DB trả cả JSON và metadata]
 B --> C[API bỏ JSON và trả metadata]
 end
 subgraph AFTER[Sau]
 D[API yêu cầu danh sách] --> E[DB chỉ lấy metadata cần thiết]
 E --> F[API trả kết quả]
 end
```

**Giải pháp.** Giữ Repository interface, thay JPA bằng JDBC có tham số ở các đường truy cập sơ đồ và phiên bản cần tối ưu; các bảng khác vẫn dùng JPA.

- Projection: chỉ lấy các cột cần thiết; lấy danh sách và tổng số trong một câu SQL.
- Index và truy vấn phù hợp: giảm công việc tìm kiếm, sắp xếp và đếm. `LATERAL` cho phép tách phần đếm với phần lấy trang để tận dụng index.
- Ghi có điều kiện: `UPDATE ... WHERE version = :expected RETURNING ...` kiểm tra version ngay tại database; không khớp trả HTTP 409.
- Snapshot/restore: sao chép JSON trực tiếp trong database, cùng transaction, thay vì chuyển qua JVM.

**Kết quả kiểm thử E2E (cache tắt):**

| Thao tác | SQL trước → sau | Số lượt chuyển nội dung JSON trước → sau |
|---|---:|---:|
| Danh sách 20 sơ đồ | 4 → **1** | 21 → **0** |
| Cập nhật sơ đồ | 3 → **2** | 3 → **1** |
| Lưu phiên bản | 4 → **2** | 2 → **1** |
| Khôi phục | 6 → **4** | 4 → **1** |

**Kaggle, phiên b12, C0 so với C1:**

| Chỉ số | Trước | Sau | Cải thiện |
|---|---:|---:|---:|
| P95 tại tải 200 req/s | 100,8 ms | 9,0 ms | −91% |
| CPU PostgreSQL tại tải này | 1,12 nhân CPU | 0,26 nhân CPU | −77% |
| Sức chứa theo SLO (bài tăng tải riêng) | 200 req/s | 800 req/s | ×4 |

![B1 – So sánh hiệu năng](docs/images/presentation-b1.svg)

**Đánh đổi:** SQL đặc thù PostgreSQL khó bảo trì hơn ORM; index có chi phí ghi và lưu trữ; đếm chính xác và phân trang sâu vẫn tốn công. Kết quả B1 bao gồm cả tối ưu serialization JSON của API, không chỉ JDBC. B1 riêng giảm SQL/request W3 khoảng 31%, chưa đạt mục tiêu 50%.

**Bằng chứng:** [ADR B1](docs/adr/0002-toi-uu-truy-cap-du-lieu.md) · [Adapter](src/main/java/com/diagramio/infrastructure/diagram/DiagramRepositoryAdapter.java) · [Index V4](src/main/resources/db/migration/V4__phase2_indexes.sql) · [CSV b12](bench/results/20261126-144513-b12/summary.csv) · [Test SQL](src/test/java/com/diagramio/e2e/SqlPerRequestE2eTest.java)

## 4. B2–B3 – Cache và quyền truy cập

### B2. Giảm truy vấn lặp lại nhưng không để cache ghi đè dữ liệu mới

**Vấn đề:** nhiều người mở cùng sơ đồ khiến database phải đọc lại nội dung. Cache đơn giản cũng có thể sai: API A bắt đầu đọc version 5; API B ghi version 6 và xóa cache; A đọc xong muộn rồi đưa version 5 trở lại cache.

```mermaid
sequenceDiagram
 participant A as API A
 participant D as Database
 participant B as API B
 participant R as Cache
 A->>D: Bắt đầu đọc v5
 B->>D: Ghi v6 và commit
 B->>R: Cập nhật / vô hiệu hóa v5
 D-->>A: Kết quả đọc cũ v5
 A->>R: Thử nạp v5
 R-->>A: Từ chối vì version đã cũ
```

**Giải pháp:** cache hai tầng (Caffeine trong từng JVM, Redis dùng chung), bọc Repository bằng Decorator. Chỉ cập nhật sau commit; mốc version tối thiểu, dấu xóa (tombstone) và thế hệ cache (epoch) giúp chặn việc nạp lại dữ liệu cũ. Redis Pub/Sub thông báo cho các API khác. Nếu mất heartbeat kênh thông báo, bỏ L1; khi lệnh Redis lỗi, tạm bỏ L2. Database vẫn quyết định version khi ghi. ETag cho phép client nhận HTTP 304 không cần tải lại nội dung nếu version chưa đổi, sau khi kiểm quyền.

### B3. Không cho dùng link đã bị thu hồi

**Vấn đề:** cache quyền có thể nhớ rằng link còn hợp lệ, trong khi chủ sở hữu vừa thu hồi quyền ở API khác. TTL ngắn chỉ giảm thời gian sai, không loại bỏ nguy cơ.

**Giải pháp:** dùng Redis chung để lưu kết quả tra token theo SHA-256. Trước khi thay đổi quyền, đặt dấu “đang đổi quyền”; trong thời gian đó request phải tra database và kết quả đọc cũ không được nạp lại cache. Sau commit, dọn key. Nếu không đặt được dấu, trả 503 và không thực hiện thay đổi quyền. Đây là lựa chọn ưu tiên tính đúng đắn của quyền hơn việc luôn chấp nhận thao tác thu hồi.

| Phép đo riêng, tải đọc hỗn hợp 400 req/s | Trước | Sau |
|---|---:|---:|
| B2 L1 – SQL/request | 1,49 | **0,87 (−42%)** |
| B2 L1 – P95 | 12,8 ms | 13,7 ms |
| B3 – SQL/request | 0,82 | **0,66 (−20%)** |
| B3 – P95 | 14,0 ms | 16,5 ms |
| B3 – tỷ lệ tra token trúng cache | — | 80% |

**Phát hiện trong quá trình kiểm thử:** phiên b12 có 6 lỗi 409 sai; sau khi sửa cơ chế version và để database quyết định kết quả ghi, phiên b3 có 0 lỗi 409 trong 28 lượt. Hai phiên khác warm-up và cách gửi ETag, nên không dùng chênh lệch độ trễ giữa chúng để cô lập tác động. Test hai API kiểm chứng request đầu tiên sau thu hồi bị từ chối, cùng kịch bản đổi role và đóng phiên STOMP qua link bị thu hồi.

**Đánh đổi:** ít SQL hơn không đồng nghĩa mọi request nhanh hơn. Redis thêm lượt mạng và serialization, L1 tốn heap. Trong tải thiên ghi W1 ở b12, thêm L2 cho một JVM làm throughput giảm 1.156 → 950 req/s (−18%). Khi Redis lỗi, đọc token có đường dự phòng về DB nhưng đổi quyền có thể trả 503.

[B2 ADR](docs/adr/0003-cache-hai-tang-etag.md) · [B3 ADR](docs/adr/0004-cache-token-chia-se.md) · [Cache sơ đồ](src/main/java/com/diagramio/infrastructure/cache/DiagramCache.java) · [Cache quyền](src/main/java/com/diagramio/infrastructure/cache/CachingShareRepository.java) · [CSV b3](bench/results/20261127-152353-b3/summary.csv) · [Test hai API](src/test/java/com/diagramio/e2e/TwoInstanceCacheE2eTest.java)

## 5. B4 – Duy trì phục vụ khi API gặp sự cố

**Vấn đề:** một API duy nhất dừng thì client không còn đường truy cập, dù database vẫn hoạt động.

**Giải pháp:** triển khai nhiều bản sao API stateless sau Nginx, dùng `least_conn` (ưu tiên backend có ít kết nối đang hoạt động). Nginx phát hiện lỗi thụ động và chuyển request phù hợp sang instance khác. Không tự retry POST/PATCH đã gửi đến upstream vì có nguy cơ lặp nghiệp vụ. Khi restart có kế hoạch, rút instance khỏi Nginx, chờ request đang xử lý kết thúc, khởi động lại, chờ readiness và warm-up 60 giây rồi mới rút instance tiếp theo.

```mermaid
flowchart LR
 C[Client] --> N[Nginx]
 N -.->|API chết| A[API A]
 N --> B[API B]
 N --> D[API C]
 B --> P[(PostgreSQL)]
 D --> P
 style A stroke:#b91c1c,stroke-dasharray: 5 5
```

| Kịch bản | Kết quả quan sát |
|---|---|
| W7 – dừng đột ngột một API, tải 400 req/s | 1 và 2 POST lỗi 5xx trên 48.205 và 47.947 request trong hai cửa sổ sự cố; ổn định lại **1 và 4 giây** |
| W7r – restart cuốn chiếu | 0 lỗi 5xx trong cửa sổ đo 420 giây; P99 đỉnh 5 và 13 giây; cả quá trình restart kết thúc sau cửa sổ đo |
| b4 – 1 API so với 3 API, tổng 3 vCPU và 2 GB heap | 1 API: 800/700 req/s; 3 API: 600/700 req/s |

**Kết luận:** đạt mục tiêu W7 (lỗi dưới 1%, ổn định dưới 10 giây). Không có phép đo W7 định lượng trên C0; hạn chế của pha 1 được xác định từ topology. Chạy nhiều JVM trên cùng máy không tạo thêm CPU, lại chia heap và phát sinh JIT/GC/cache riêng. B4 tăng tính sẵn sàng khi lỗi tiến trình nhưng **chưa chứng minh tăng thông lượng**. PostgreSQL và Nginx vẫn là điểm lỗi chung. Không khẳng định restart hoàn toàn không gián đoạn chỉ vì chưa thấy 5xx.

**Demo chạy thật** (máy dev, 2 API sau Nginx): một vòng lặp gọi API qua Nginx mỗi 0,3 giây, trong lúc dừng một API rồi bật lại.

![Demo B4 – dừng một API](docs/pha-2/demo-anh/b4-tat-mot-instance.png)

- **Kết quả:** 27/27 request trả 200. API bị dừng tắt êm trong dưới 1 giây; request rơi đúng lúc nó đang tắt được Nginx gửi lại sang API còn lại.
- **Ý nghĩa:** người dùng không thấy gián đoạn khi một API dừng, vì API không giữ trạng thái riêng (JWT tự kiểm tra được, cache dùng chung trên Redis). Demo dừng có kế hoạch (SIGTERM) và chỉ gọi GET; W7 dừng đột ngột dưới tải có POST, nên vẫn mất 1–2 POST đang xử lý dở mà Nginx không được phép gửi lại.

[ADR B4](docs/adr/0006-mo-rong-ngang-san-sang.md) · [Nginx](deploy/nginx/server.conf) · [Rolling restart](deploy/rolling-restart.sh) · [Timeline W7](bench/results/20261213-135759-final/charts/incident_Cf3h_w7_fixed400_r1.png) · [Timeline W7r](bench/results/20261213-135759-final/charts/incident_Cf3h_w7r_fixed400_r1.png) · [Đo b4](bench/results/20261128-050730-b4/report.md)

## 6. B8 – Cộng tác chỉnh sửa sơ đồ

**Vấn đề đặc thù:** A sửa tên node X, B di chuyển node Y. Cả hai đọc version 5 rồi PUT toàn bộ JSON. A ghi thành công thành version 6; B bị 409 dù hai người sửa hai node khác nhau. Optimistic locking bảo vệ dữ liệu, nhưng phạm vi phát hiện xung đột quá rộng.

```mermaid
sequenceDiagram
 participant A as Người A
 participant S as Server
 participant B as Người B
 Note over A,B: Cả hai bắt đầu từ version 5
 A->>S: PUT toàn sơ đồ, version 5
 S-->>A: Thành công, v6
 B->>S: PUT toàn sơ đồ, version 5
 S-->>B: 409, phải đọc lại
```

**Giải pháp:** PATCH gửi thao tác thay vì cả tài liệu. Server khóa dòng của sơ đồ, đọc trạng thái mới nhất và áp dụng thao tác hợp lệ theo thứ tự. Một thao tác trên version cũ vẫn có thể thành công nếu còn hợp lệ; version tương lai bị từ chối. Ghi nội dung và nhật ký `diagram_ops` trong cùng transaction, sau commit mới phát sự kiện STOMP/WebSocket (qua Redis giữa các API).

```mermaid
sequenceDiagram
 participant A as Người A
 participant S as API
 participant D as PostgreSQL
 participant B as Người B
 B->>S: Đăng ký nhận sự kiện
 A->>S: PATCH sửa node X
 S->>D: Áp dụng và commit v6 + log
 S-->>A: Thành công v6
 S-->>B: Thông báo v6
 B->>S: PATCH di chuyển node Y từ v5
 S->>D: Áp dụng lên bản mới nhất, commit v7
 S-->>B: Thành công v7
 S-->>A: Thông báo v7
```

Nếu client thiếu version, gọi `GET ops?since=version` để lấy thao tác bị bỏ lỡ; nếu log không còn đủ, trả 410 để tải lại sơ đồ. Khi test phát hiện sự kiện giữa các API có thể đến sai thứ tự, nhóm thêm `EventSequencer` (chờ version thiếu tối đa 100 ms rồi cho client bắt kịp từ log). Quyền của phiên đang mở cũng được kiểm tra lại. Đây không phải CRDT hay OT; chưa hỗ trợ hợp nhất offline theo các cơ chế đó.

| W4 – 20 người, một sơ đồ khoảng 50 KB, một API | GET/PUT trước B8 (C7) | PATCH/STOMP (C8) |
|---|---:|---:|
| Chỉnh sửa hoàn tất/giây | 7,2 | **19,9** |
| Tỷ lệ 409 trên lượt ghi | 88,3% | **0%** |
| P95 lan truyền cập nhật | 2.685 ms | **68 ms** |
| Byte gửi mỗi chỉnh sửa | khoảng 417 KB | **117 B** |

![So sánh cộng tác W4](docs/images/phase2-w4-collaboration.svg)

Kết quả gồm cả hành vi client (retry, polling và đọc lại); k6 của C7 sát trần CPU. Đây là đối chứng ngay trước B8, không phải benchmark trực tiếp tag pha 1. Lượt cuối chạy 3 API: 20 người đạt P95 lan truyền 47 ms, 0% 409, không ghi nhận version thiếu/đảo thứ tự; 50 người đạt 232 ms, vượt mục tiêu 200 ms.

**Đánh đổi:** server vẫn đọc/ghi toàn bộ JSON và khóa một dòng cho mỗi batch. Một sơ đồ rất nóng vẫn bị giới hạn bởi ghi tuần tự. Thêm API có thể phục vụ nhiều sơ đồ khác nhau, không loại bỏ giới hạn này. Không khẳng định mọi chỉnh sửa cùng node đều được hợp nhất không xung đột.

**Demo chạy thật:** sơ đồ ở version 2 có bảng User và Order; A và B cùng gửi thao tác dựa trên version 2.

![Demo B8 – hai người cùng sửa](docs/pha-2/demo-anh/b8-hai-nguoi-cung-sua.png)

- **Kết quả:** PATCH của A (đổi tên User thành Customer) trả 200, version 3. PATCH của B (kéo Order xuống), vẫn dựa trên version 2, trả 200, version 4. PUT toàn sơ đồ với version 2 (cách pha 1) trả 409.
- **Ý nghĩa:** xung đột được xét theo từng phần tử thay vì cả tài liệu, nên hai người sửa hai bảng khác nhau đều thành công. PUT vẫn giữ optimistic locking, nên không ghi đè mất thay đổi của người khác.

[ADR B8](docs/adr/0010-cong-tac-theo-thao-tac.md) · [CollaborationService](src/main/java/com/diagramio/domain/collab/CollaborationService.java) · [EventSequencer](src/main/java/com/diagramio/infrastructure/collab/EventSequencer.java) · [CSV b8](bench/results/20261213-044756-b8/summary.csv) · [Test thứ tự](src/test/java/com/diagramio/e2e/CollaborationOrderingE2eTest.java)

## 7. B5 – Bảo vệ hệ thống khi tải đăng nhập tăng

**Vấn đề:** BCrypt cố ý tốn CPU để chống dò mật khẩu. Khi có nhiều request đăng nhập, chúng tranh CPU với request đọc/sửa sơ đồ dù hai nghiệp vụ không liên quan.

**Giải pháp:** kết hợp giới hạn tần suất (token bucket) theo IP và email với Bulkhead (giới hạn số tác vụ băm mật khẩu chạy đồng thời). Redis giữ bộ đếm dùng chung, có giới hạn cục bộ khi Redis lỗi. Vượt hạn mức trả 429, không vào được bulkhead đúng hạn trả 503, kèm Retry-After. Header địa chỉ chỉ được tin từ proxy tin cậy. Ngoài ra refresh token lưu dạng hash, xoay token và thu hồi cả họ token khi phát hiện dùng lại token đã xoay.

```mermaid
flowchart LR
 L[Đăng nhập] --> R[Giới hạn IP và email]
 R --> B[Bulkhead]
 B --> H[BCrypt]
 C[Đọc / sửa sơ đồ] --> A[API nghiệp vụ]
 R -.->|Quá hạn mức| E[429]
 B -.->|Không có suất| F[503]
```

| W5 – API nền 400 req/s, thêm 100 lượt đăng nhập/s trong 60 giây | Tắt B5 | Bật B5, bulkhead 1 |
|---|---:|---:|
| P95 API nền trước tải đăng nhập | 14,6 ms | 15,7 ms |
| P95 trong tải đăng nhập | 10.478 ms | **31,3 ms** |
| Tỷ lệ lỗi API nền | 0,51% | **0%** |
| Iteration k6 không gửi được | 20.386 | **128** |
| Số lần sai được kiểm tra/tài khoản bị dò | 26,8 | **5** |

![B5 – Độ trễ trong tải đăng nhập](docs/images/presentation-b5.svg)

Hai cấu hình dùng cùng jar. P95 được tổng hợp theo các ô 10 giây và hai lượt đo; đối chứng tắt B5 không phát đủ tải đăng nhập dự kiến vì client phải chờ. Giải pháp bảo vệ API sơ đồ rất tốt so với đối chứng, nhưng P95 vẫn tăng khoảng 99% so với chính mức trước bão, chưa đạt mục tiêu tăng tối đa 20%.

**Đánh đổi:** bulkhead 1 chỉ cho khoảng 21% lượt đăng nhập hợp lệ nhận HTTP 200; bulkhead 2 tăng lên khoảng 35% nhưng P95 API nền trong bão tăng lên 45,4 ms. Tùy chọn giới hạn ngân sách CPU BCrypt ở v2.9-b5r mặc định tắt và chưa có số đo Kaggle.

**Demo chạy thật:** thử mật khẩu sai 6 lần liên tiếp cho một email không tồn tại.

![Demo B5 – chống dò mật khẩu](docs/pha-2/demo-anh/b5-chong-do-mat-khau.png)

- **Kết quả:** lần 1–5 trả 401, lần 6 trả 429 kèm `Retry-After: 180`.
- **Ý nghĩa:** bộ đếm theo email nằm trên Redis nên dùng chung cho mọi API, gửi sang API khác cũng không lách được. Lần bị chặn trả 429 trước khi băm mật khẩu nên không tốn CPU. Email không tồn tại bị đếm như email thật, nên không dò ra được email nào có tài khoản. Đây chính là con số 5 lần sai mỗi tài khoản trong bảng W5.

[ADR B5](docs/adr/0007-bao-ve-dang-nhap.md) · [BoundedPasswordHasher](src/main/java/com/diagramio/infrastructure/security/BoundedPasswordHasher.java) · [AuthService](src/main/java/com/diagramio/domain/auth/AuthService.java) · [CSV b5](bench/results/20261201-131556-b5/summary.csv)

## 8. B6 – Xuất sơ đồ bất đồng bộ

**Vấn đề:** export PNG là chức năng bổ sung pha 2. Nếu render ngay trong request HTTP, nhiều ảnh lớn cùng lúc giữ nhiều bộ nhớ và CPU của API. Đối chứng đồng bộ trong phiên b6 đã làm API hết heap 2 GB.

**Giải pháp:** Queue-Based Load Leveling và Async Request–Reply. API tạo job và lưu ảnh chụp nội dung tại thời điểm yêu cầu vào PostgreSQL, trả HTTP 202 cùng địa chỉ tra trạng thái. Worker có heap riêng, nhận job bằng `FOR UPDATE SKIP LOCKED`, render ngoài transaction nhận việc, rồi lưu kết quả. Khi lease 60 giây hết hạn, worker khác có thể nhận lại job và tăng số lần thử (`attempts`). PostgreSQL chỉ nhận kết quả nếu số lần thử vẫn khớp và job còn ở trạng thái `running`. LISTEN/NOTIFY đánh thức worker, polling là đường dự phòng. API kiểm lại quyền khi xem job/tải file.

```mermaid
sequenceDiagram
 participant C as Client
 participant A as API
 participant D as PostgreSQL job queue
 participant W as Worker
 C->>A: Yêu cầu xuất PNG
 A->>D: Lưu job và nội dung
 A-->>C: 202 + URL trạng thái
 W->>D: Nhận job
 W->>W: Render PNG
 W->>D: Lưu kết quả
 C->>A: Kiểm tra trạng thái / tải file
 A-->>C: Kết quả nếu đã hoàn thành và có quyền
```

| W6 – 30 PNG lớn trong 10 giây, API nền 400 req/s | Đồng bộ C6s | Hàng đợi C6, 1 worker nice 10 |
|---|---:|---:|
| P95 API nền trong đợt xuất | 238,3 ms | **17,9 ms** |
| Lượt 1: file hoàn tất | 24/30 | **30/30** |
| Lượt 2: file hoàn tất | 17/30 | **30/30** |
| Heap API | Có sự cố hết heap | API tiếp tục phục vụ |

![Kết quả export W6](docs/images/phase2-w6-export.svg)

W6k: dừng worker đang render, worker còn lại nhận lại job hết lease; mỗi lượt hoàn thành đủ 30 file, job bị ảnh hưởng mất khoảng 62 giây.

**Đánh đổi:** client phải chờ và kiểm tra trạng thái, database lưu job và dữ liệu tạm. Heap riêng không có nghĩa CPU riêng: P95 API nền vẫn tăng 64% so với trước đợt export. Đo lại b6r với một worker SCHED_IDLE (ưu tiên CPU rất thấp) tăng tổng hợp 29%, chỉ đạt ngưỡng một trong hai lượt; hai worker tăng 84%. Mục tiêu hoàn tất file đạt, mục tiêu tăng P95 không quá 20% chưa đạt ổn định. Chưa đo worker trên CPU riêng.

**Demo chạy thật:** xuất PNG sơ đồ vừa sửa ở demo B8.

![Demo B6 – xuất PNG qua hàng đợi](docs/pha-2/demo-anh/b6-xuat-file-qua-hang-doi.png)

- **Kết quả:** API trả 202 ngay, kèm `Location` và `Retry-After: 1`. Worker vẽ xong sau 0,6 giây (`renderedVersion` 4). File tải về là PNG có cả thay đổi của A và B.
- **Ý nghĩa:** API chỉ ghi job rồi trả lời; việc vẽ tốn CPU và bộ nhớ chạy ở worker riêng, nên không chiếm heap của API. Nội dung sơ đồ được chụp lại lúc yêu cầu, nên file đúng với version tại thời điểm bấm.

[ADR B6](docs/adr/0008-xuat-so-do-bat-dong-bo.md) · [Worker](src/main/java/com/diagramio/infrastructure/export/ExportWorker.java) · [Repository job](src/main/java/com/diagramio/infrastructure/export/JdbcExportJobRepository.java) · [CSV b6](bench/results/20261205-132054-b6/summary.csv) · [CSV b6r](bench/results/20261214-124227-b6r/summary.csv)

## 9. B7 – Tối ưu dung lượng lịch sử

**Vấn đề:** mỗi lần lưu snapshot giữ một bản JSON đầy đủ. Khi khôi phục, hệ thống có thể lưu lại nội dung đã tồn tại.

**Giải pháp:** tách metadata phiên bản khỏi nội dung bất biến. Dùng hash để nhận diện JSON trùng trong cùng sơ đồ; các phiên bản giống nhau cùng tham chiếu một nội dung. Không phải delta encoding: chỉ cần một node khác thì vẫn tạo một khối nội dung mới.

```mermaid
flowchart LR
 V1[Version 1] --> H1[Nội dung A]
 V2[Version 2] --> H2[Nội dung B]
 V3[Version 3 - sao lưu trước khi khôi phục] --> H2
 D[Sơ đồ hiện tại sau khi khôi phục] --> H1
```

Khi sơ đồ đang ở B và người dùng khôi phục A, hệ thống tạo Version 3 để sao lưu B rồi chép A vào sơ đồ hiện tại. Nếu người dùng lưu thêm một snapshot, phiên bản mới sẽ dùng lại khối nội dung A.

| WH – 1.000 sơ đồ, 50 vòng sửa khoảng 2% node, khôi phục mỗi 5 vòng | Dung lượng lịch sử tăng thêm |
|---|---:|
| C6 – snapshot đầy đủ | 550,7 MB |
| C7 – khử trùng theo hash, pglz | **468,0 MB (−15%)** |
| C7z – khử trùng theo hash, LZ4 | 548,3 MB (−0,4%) |

![B7 – Dung lượng lịch sử](docs/images/presentation-b7.svg)

Trong khoảng 59.000 phiên bản phát sinh, khoảng 9.000 bản sao lưu dùng lại nội dung. B7 từng làm P95 lưu snapshot tăng 47,0 → 60,2 ms vì phải tính hash khi giữ khóa; V8 tính sẵn hash, lưu cùng JSON. P95 lượt cuối là 50,9 ms (khác phiên, chỉ dùng đối chiếu xu hướng).

**Đánh đổi:** thêm bảng, index, chi phí hash; migration V7 làm dữ liệu lịch sử có sẵn tăng từ 604,7 lên 650,3 MB trên dữ liệu mẫu. Mục tiêu giảm 50% WH **chưa đạt**. Delta encoding có thể tiết kiệm thêm nhưng tăng độ phức tạp khi dựng lại bản cũ. Mức giảm 31–45% byte/phiên bản ở W1–W3 là workload khác, không thay cho kết quả WH.

[ADR B7](docs/adr/0009-luu-phien-ban-theo-noi-dung.md) · [Migration V7](src/main/resources/db/migration/V7__version_contents.sql) · [Migration V8](src/main/resources/db/migration/V8__diagram_content_hash_not_null.sql) · [CSV b7](bench/results/20261207-201055-b7/summary.csv)

## 10. Kết quả toàn hệ thống

So sánh C0 (baseline pha 1 chạy lại) với Cf (pha 2, một API sau Nginx có cache hai tầng) trong phiên Kaggle final. Đây là tác động tổng hợp, không quy cho riêng B1 hay cache.

| Kịch bản | Chỉ số | C0 | Cf |
|---|---|---:|---:|
| W2 tăng tải | Sức chứa lượt 1 | 200 req/s | **600 req/s** |
| W2 tăng tải | Sức chứa lượt 2 | 200 req/s | **200 req/s** |
| W2 đặt 400 req/s | Throughput thực tế | 264 req/s | **400 req/s (+52%)** |
| W2 đặt 400 req/s | P95 | 5.644 ms (C0 quá tải) | **25,4 ms** |
| W2 đặt 400 req/s | SQL/request | 2,14 | **0,64 (−70%)** |
| W2 đặt 400 req/s | Khối PostgreSQL/request | 864 | **113 (−87%)** |
| W3 sơ đồ lớn, 20 req/s | P95 mọi thao tác | 171,5 ms | **117,9 ms (−31%)** |
| W3 sơ đồ lớn | P95 lưu phiên bản | 161,7 ms | **50,9 ms (−69%)** |
| W1 thiên ghi, 50 VU | Throughput | 909 req/s | 929 req/s (+2%) |
| W1 thiên ghi | P95 | 127,7 ms | 119,5 ms (−6%) |

Ở tải đặt 400 req/s, C0 chỉ hoàn tất khoảng 264 req/s nên P95 phản ánh thời gian xếp hàng khi quá tải. Phép đo này cho thấy Cf theo kịp tải. Biểu đồ tăng tải bên dưới dùng để so sức chứa theo cùng ngưỡng SLO.

![Toàn hệ thống – tải 400 req/s](docs/images/presentation-final.svg)

![W2 – P95 theo tải đặt trong hai lần lặp](docs/images/phase2-w2-capacity.svg)

**Vì sao lượt 2 chỉ đạt 200 req/s?** Ở bậc 300 req/s, Cf có P95 381 ms và chỉ hoàn thành 274,5 req/s. Sau đó đạt lại ở 400 và 500. Quy tắc đo yêu cầu đạt liên tục từ bậc thấp, nên sức chứa lượt này vẫn là 200. Phiên có lỗi Redis nhưng thiếu chuỗi metric để chứng minh nguyên nhân của lần khựng. Trung vị hai lượt là 400 req/s so với 200 của C0; chỉ có hai lần lặp, không nên gọi đây là mức tăng ổn định đã được chứng minh.

**Vì sao B1 riêng gấp 4 nhưng pha 2 tổng thể không gấp 4?** Khác phiên đo, mã và cấu hình. Pha 2 tổng thể còn có Nginx, Redis và chi phí đồng bộ. W1 thiên ghi chỉ cải thiện nhẹ. Cần nhiều lần lặp để xác định sức chứa ổn định.

[CSV final](bench/results/20261213-135759-final/summary.csv) · [Báo cáo final](bench/results/20261213-135759-final/report.md) · [Phân tích chi tiết](docs/pha-2/ket-qua.md#131-so-sánh-c0--c-final)

## 11. Phương pháp kiểm thử

### Mốc phiên bản

| Ký hiệu | Ý nghĩa |
|---|---|
| v1.0-phase1 (`35503aa`) | Mã nộp pha 1 |
| C0 – v2.0-m0 (`15f2356`) | Pha 1 bổ sung công cụ đo, dùng PostgreSQL 16; domain/adapter nghiệp vụ giữ nguyên theo báo cáo gốc |
| C1, C2, C3... | Các cấu hình đối chứng riêng để đánh giá từng thay đổi |
| Cf – v2.8.1 (`62115a8`) | Pha 2, một API trong lượt final |
| Cf3h – v2.8.1 | Ba API trong lượt final, mỗi JVM heap 2 GiB và pool 4 |
| main (`7712f77`) | Mốc khảo sát báo cáo gốc; có tùy chọn BCrypt mới chưa đo Kaggle |

[Ma trận và commit thực tế](bench/results/20261213-135759-final/configs.txt) · [ADR phương pháp](docs/adr/0001-phuong-phap-do.md)

### Môi trường phiên final

| Yếu tố | Cấu hình |
|---|---|
| Kaggle CPU | Intel Xeon 2,20 GHz; 4 vCPU từ 2 nhân vật lý có SMT; RAM 31 GiB |
| Phân tài nguyên | API, DB, Redis, Nginx dùng CPU 0–2; k6/bộ đo CPU 3 (vẫn chia sẻ một nhân vật lý) |
| Phần mềm | Java 21, Spring Boot 3.4.5, PostgreSQL 16.16, Redis 7.4.12, Nginx 1.30.9, k6 2.3.0 |
| Dữ liệu | 2.000 user, 50.000 sơ đồ, 148.345 phiên bản, 20.000 link; cùng seed 20261123 |
| C0/Cf | Một JVM heap 2 GiB, pool 12; Cf thêm Nginx và cache |
| Thời gian | Hai lượt xen kẽ; warm-up 180 giây; đo cố định thường 180 giây; W7r 420 giây |

### Kịch bản kiểm thử

| Mã | Ý nghĩa |
|---|---|
| W1 | Thiên ghi: tạo, sửa, lưu, khôi phục, chia sẻ; 50 user ảo ở final |
| W2 | 85% đọc, 15% ghi; tải hỗn hợp, chọn sơ đồ theo độ phổ biến |
| W3 | Thao tác trên sơ đồ lớn |
| W4 | 20 hoặc 50 người sửa cùng một sơ đồ, mỗi người một node |
| W5 | Tải đăng nhập đột biến trong khi API vẫn phục vụ W2 |
| W6 / W6k | Xuất nhiều PNG lớn / dừng worker đang xử lý |
| W7 / W7r | Dừng một API / restart lần lượt các API |
| WH | Tạo lịch sử lâu dài bằng sửa và khôi phục |

**Cách đọc chỉ số:**

- Throughput: số request thực sự hoàn tất mỗi giây, khác với tốc độ tải đặt.
- P95: khoảng 95% request có thời gian phản hồi không vượt giá trị này. P99 tương tự cho 99%.
- SLO: mục tiêu chất lượng; sức chứa W2 là bậc tải cao nhất đạt liên tục P95 ≤ 100 ms, tỷ lệ lỗi dưới 1%, throughput ít nhất 95% tải đặt. Mỗi bậc tăng 100 req/s, kéo dài 30 giây.
- SQL/request: số câu SQL trung bình; khối PostgreSQL/request tính từ các lượt hit và đọc, không đồng nghĩa số lượt đọc đĩa vật lý.
- Iteration bị bỏ: bộ tạo tải không phát được lượt theo lịch; cần xem cùng throughput và tỷ lệ lỗi.

**Giới hạn phương pháp:** hai lượt lặp chưa đủ kết luận ổn định dài hạn; các phiên Kaggle khác nhau có thể khác hiệu năng VM. Bộ tạo tải cũng có thể sát trần. Không so trực tiếp kết quả Locust pha 1 với k6 pha 2 vì khác workload và cách đo. Các bảng E2E đếm SQL không phải benchmark Kaggle. Không so các số đo riêng khác phiên để suy ra quan hệ nhân quả.

[Notebook](bench/kaggle/diagramio-bench.ipynb) · [Hướng dẫn benchmark](bench/README.md) · [Môi trường](bench/results/20261213-135759-final/env.txt) · [Manifest](bench/results/20261213-135759-final/manifest.json) · [Mã tính chỉ số](bench/analysis/report.py)

## 12. Kết luận

| Mục tiêu chất lượng | Kết quả |
|---|---|
| QA-P1/P2/P3 – Hiệu năng đọc và truy vấn | Đạt theo thống kê của bộ đo; sức chứa hai lượt biến động; SQL W3 2,17 → 0,65/request |
| QA-A1 – Chịu lỗi một API | Đạt W7: dưới 1% lỗi, ổn định dưới 10 giây |
| QA-C1 – Cộng tác 20 người | Đạt: 0% 409, P95 47 ms ở final; 50 người vượt 200 ms |
| QA-SEC1 / QA-M1 – Thu hồi quyền và ranh giới domain | Có kiểm chứng tự động; chưa đo công sức thay đổi tính năng |
| QA-R1 – Bảo vệ API khi tải đăng nhập lớn | Đạt một phần: hạn chế dò mật khẩu, chưa đạt ngưỡng tăng P95 ≤ 20% |
| QA-P4 – Cô lập export | Đạt một phần: hoàn thành đủ file, chưa đạt ngưỡng P95 ổn định |
| QA-S1 – Mở rộng thông lượng theo số API | Chưa đạt trên cùng một máy |
| QA-ST1 – Giảm 50% dung lượng lịch sử WH | Chưa đạt: giảm 15% |

**Các bài học kiến trúc:** giảm lượng công việc không cần thiết trước khi thêm tài nguyên; cache cần cơ chế nhất quán và bảo mật; dự phòng không đồng nghĩa tăng throughput; cô lập bộ nhớ không đồng nghĩa cô lập CPU; tối ưu cộng tác phải dựa vào đặc thù nghiệp vụ. Nhóm giữ kiến trúc phân tầng, dùng Repository/Decorator, Queue-Based Load Leveling, Async Request–Reply, Bulkhead, Pub/Sub và các chiến thuật phù hợp thay vì chuyển sang microservices chỉ để tăng số lượng thành phần.

**Hướng tiếp theo:** đo nhiều lần W2, lưu metric Redis/JIT; đo W7r với 300 req/s và 600 giây; thử worker có CPU riêng và ngân sách CPU BCrypt; đánh giá mở rộng khi cấp thêm CPU theo instance; thử delta kèm snapshot định kỳ và đo chi phí khôi phục. Đây là đề xuất, chưa phải kết quả đã triển khai/kiểm chứng đầy đủ.

[Bảng mục tiêu gốc](docs/pha-2/ket-qua.md#5-đánh-giá-theo-thuộc-tính-chất-lượng) · [ArchitectureTest](src/test/java/com/diagramio/ArchitectureTest.java) · [Hướng phát triển](docs/viec-tiep-theo.md)

## Phụ lục – Demo và phản biện

### Thứ tự trình bày đề xuất

1. Mục 1–2: giới thiệu bài toán và sơ đồ kiến trúc (ngắn).
2. B1: giải thích vì sao đọc JSON thừa gây tốn CPU/băng thông; chiếu bảng và biểu đồ.
3. B2–B3: minh họa cache race và thu hồi link giữa hai API.
4. B4 và B8: cho thấy khả năng chịu lỗi và giải quyết xung đột đặc thù sơ đồ.
5. B5, B6: minh họa tải nặng ảnh hưởng nghiệp vụ chính và cách cô lập.
6. B7, kết quả tổng thể và các mục tiêu chưa đạt: trình bày ngắn nhưng minh bạch.

### Demo kỹ thuật

Kết quả demo chạy thật đã chèn ngay trong mục 5–8 (ảnh ở `docs/pha-2/demo-anh/`). Kịch bản thao tác Swagger: [docs/pha-2/demo.md](docs/pha-2/demo.md).

Chạy trước trên máy có Java 21 và Docker; Testcontainers tạo các thành phần cần thiết. Các lệnh Bash:

```bash
./mvnw -q -Dtest=SqlPerRequestE2eTest,TwoInstanceCacheE2eTest test
./mvnw -q -Dtest=CollaborationOrderingE2eTest,ExportWorkerProcessE2eTest test
```

PowerShell: dùng `./mvnw.cmd` và đặt đối số `-Dtest=...` trong dấu nháy.

| Demo | Điều cần chứng minh |
|---|---|
| SQL | Danh sách 1 SQL, không chuyển JSON; restore 4 SQL, 1 lượt chuyển JSON. Kết quả ở `target/bench/sql-per-request.md`. |
| Thu hồi quyền | Request đầu tiên ở API B sau thu hồi tại A bị từ chối; phiên qua link bị đóng theo kịch bản test. |
| Cộng tác | Sự kiện giữa hai API vẫn đúng thứ tự trong kịch bản test làm chậm Redis. |
| Export | API trả 202, worker độc lập xử lý và tạo file. |

### Câu hỏi phản biện

| Câu hỏi | Trả lời ngắn |
|---|---|
| Tại sao không dùng JPA cho mọi thứ? | Các đường xử lý JSON cần kiểm soát cột, câu SQL và sao chép trong DB; vẫn dùng JPA nơi phù hợp, giữ Repository interface. |
| Cache có luôn nhanh hơn không? | Không. Giảm SQL nhưng thêm chi phí mạng, serialization và đồng bộ; W1 từng giảm throughput khi thêm L2. |
| Redis chết thì sao? | Có đường đọc dự phòng DB; cache cục bộ bị bỏ khi mất kênh đồng bộ; đổi quyền có thể trả 503 để tránh xác nhận thu hồi không an toàn. |
| Ba API có phải microservices? | Không, cùng mã, domain và DB. Mục tiêu chính ở đây là dự phòng tiến trình. |
| Tại sao B8 không dùng CRDT? | Server có thể sắp thứ tự thao tác trực tuyến; CRDT/OT phù hợp hơn với yêu cầu offline/hợp nhất phức tạp nhưng tăng chi phí triển khai. |
| Nếu mất sự kiện WebSocket? | Client lấy log theo version; nếu thiếu lịch sử thì tải lại khi nhận 410. |
| Worker cũ hoàn tất sau khi lease hết? | Nếu job vẫn `running` và chưa được nhận lại, worker cũ vẫn có thể ghi kết quả. Khi worker khác nhận lại job, số lần thử tăng nên kết quả của lượt cũ bị từ chối. |
| Vì sao giảm 15% chứ không phải 50% dung lượng? | Hash nguyên khối chỉ gộp nội dung giống hệt; các lần sửa nhỏ vẫn tạo bản mới. |
| Có thể khẳng định hệ thống chịu được 800 req/s không? | Chỉ trong phép đo riêng B1; final đạt 600 và 200 theo hai lượt, cần đo thêm để xác định mức ổn định. |

