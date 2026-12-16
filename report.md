# BÁO CÁO CẢI TIẾN KIẾN TRÚC PHẦN MỀM – DIAGRAMIO

**Nhóm 16 – Pha 2**

Trên cùng một máy Kaggle, lượt đo riêng B1 nâng sức chứa tải đọc hỗn hợp từ **200 lên 800 req/s**. Lượt đo toàn hệ thống có kết quả **200 → 600 req/s ở lần 1 và 200 → 200 req/s ở lần 2**, theo quy tắc dừng ở bậc đầu tiên vi phạm SLO. Ở tải yêu cầu 400 req/s, cấu hình cuối thực hiện **ít hơn 70% câu SQL trên mỗi request** và theo kịp tốc độ đến, trong khi C0 chỉ hoàn tất khoảng 264 req/s. Hai thay đổi có tác động trực tiếp đến người dùng là duy trì phục vụ khi một API instance chết và giảm xung đột khi nhiều người cùng sửa các phần tử khác nhau. [Đo riêng B1](docs/pha-2/ket-qua.md#3-b1-c0--c1) · [Lượt đo tổng cuối](bench/results/20261213-135759-final/report.md)

## Mục lục

- [1. Tổng quan dự án](#1-tổng-quan-dự-án)
- [2. Kiến trúc pha 1](#2-kiến-trúc-pha-1)
- [3. Ưu tiên các vấn đề](#3-ưu-tiên-các-vấn-đề)
- [4. Phân tích các cải tiến](#4-phân-tích-các-cải-tiến)
  - [4.1. Đường truy cập dữ liệu (B1)](#41-đường-truy-cập-dữ-liệu-b1)
  - [4.2. Cache và quyền truy cập (B2–B3)](#42-cache-và-quyền-truy-cập-b2b3)
  - [4.3. Sẵn sàng khi lỗi tiến trình (B4)](#43-sẵn-sàng-khi-lỗi-tiến-trình-b4)
  - [4.4. Cộng tác trên cùng sơ đồ (B8)](#44-cộng-tác-trên-cùng-sơ-đồ-b8)
  - [4.5. Bảo vệ tài nguyên đăng nhập (B5)](#45-bảo-vệ-tài-nguyên-đăng-nhập-b5)
  - [4.6. Xuất sơ đồ qua hàng đợi (B6)](#46-xuất-sơ-đồ-qua-hàng-đợi-b6)
  - [4.7. Lưu lịch sử theo nội dung (B7)](#47-lưu-lịch-sử-theo-nội-dung-b7)
- [5. Kiến trúc pha 2](#5-kiến-trúc-pha-2)
- [6. Phương pháp thực nghiệm](#6-phương-pháp-thực-nghiệm)
- [7. Tổng hợp kết quả](#7-tổng-hợp-kết-quả)
- [8. Kết luận và giới hạn](#8-kết-luận-và-giới-hạn)
- [Phụ lục. Demo và phản biện](#phụ-lục-demo-và-phản-biện)

## 1. Tổng quan dự án

DiagramIO là backend REST cho sơ đồ UML và ERD. Một sơ đồ có tài liệu JSON gồm node và edge, kích thước tối đa 2 MB, mặc định riêng tư. Chủ sở hữu có thể chia sẻ quyền xem hoặc sửa. Người có quyền sửa có thể lưu snapshot hoặc khôi phục nội dung, đồng thời hệ thống giữ lại trạng thái trước khi khôi phục. Một sơ đồ có thể được mở nhiều lần, có lịch sử dài và nhận các lần sửa đồng thời. Do đó, số lần đọc hoặc vận chuyển cả tài liệu, tính nhất quán của phiên bản và hiệu lực của việc thu hồi link đều ảnh hưởng trực tiếp đến nghiệp vụ. [Luồng nghiệp vụ](docs/luong-nghiep-vu.md) · [Hợp đồng API](docs/openapi.yaml) · [DiagramData](src/main/java/com/diagramio/domain/diagram/DiagramData.java)

Pha 1 thiết lập hợp đồng REST, phân tầng, xác thực, quyền, giao dịch và đóng gói Docker. Pha 2 tập trung vào hiệu năng và tính sẵn sàng của đường đọc/ghi, tính nhất quán giữa các bản sao API, khả năng cô lập công việc nặng và cộng tác theo thao tác. Export và cộng tác là phần mở rộng có ADR riêng. Repository hiện thực backend và hạ tầng, có Swagger UI và k6 làm client kiểm chứng. Giao diện canvas nằm ngoài phạm vi bàn giao. [README](README.md) · [Kiến trúc pha 2](docs/pha-2/kien-truc.md) · [ADR-0008](docs/adr/0008-xuat-so-do-bat-dong-bo.md) · [ADR-0010](docs/adr/0010-cong-tac-theo-thao-tac.md)

## 2. Kiến trúc pha 1

| Mốc Git | Vai trò trong báo cáo |
|---|---|
| [`v1.0-phase1`](https://github.com/vietsosad/DiagramIO_16/tree/v1.0-phase1) · `35503aa` | Mã nộp pha 1, được tag và kế hoạch pha 2 xác nhận. Dùng để đối chiếu hành vi và cấu trúc ban đầu. |
| [`v2.0-m0`](https://github.com/vietsosad/DiagramIO_16/tree/v2.0-m0) · `15f2356` | **C0**, mã pha 1 bổ sung bộ đo, Actuator/Micrometer và thiết lập PostgreSQL 16 trong môi trường đo. Phần domain và adapter nghiệp vụ giữ nguyên giữa hai tag. |
| [`v2.8.1`](https://github.com/vietsosad/DiagramIO_16/tree/v2.8.1) · `62115a8` | Mã ứng dụng của **Cf** và **Cf3h**. Tag `v2.8-final` (`b8e3aed`) chứa ma trận điều phối lượt đo tổng cuối. |
| `main` · `7712f77` | Mốc khảo sát mã hiện tại. Có thêm ngân sách CPU BCrypt tùy chọn từ `v2.9-b5r`, mặc định tắt và chưa có số Kaggle cho tùy chọn này. |

[Căn cứ chọn C0](docs/ke-hoach-pha-2.md) · [ADR phương pháp đo](docs/adr/0001-phuong-phap-do.md) · [Commit thực tế của từng cấu hình](bench/results/20261213-135759-final/configs.txt)

```mermaid
flowchart LR
    C["Client API"] -->|"REST / JSON"| F
    subgraph APP["Một tiến trình Spring Boot"]
        F["Filter JWT và X-Share-Token"] --> A["API: controller và DTO"]
        A --> D["Nghiệp vụ: sơ đồ, quyền, chia sẻ, phiên bản"]
        D --> P["Repository và TransactionRunner"]
        I["Adapter JPA / Hibernate"] -.->|"Hiện thực port"| P
    end
    I -->|"SQL / giao dịch"| DB[("PostgreSQL: sơ đồ, snapshot, link, tài khoản")]
```

Pha 1 là **monolith phân tầng**. API chuyển request cho service, domain gọi repository interface và tầng hạ tầng hiện thực các interface bằng Spring Data JPA. Spring Boot lắp các dependency qua cấu hình. Filter nhận diện caller bằng JWT hoặc link. Quyền trên từng sơ đồ được kiểm tra trong domain. Các đường dẫn dùng token chia sẻ cần tra PostgreSQL khi xác thực token. Docker Compose của tag pha 1 triển khai một API và một PostgreSQL 15. [Cấu hình triển khai pha 1](https://github.com/vietsosad/DiagramIO_16/blob/v1.0-phase1/docker-compose.yml) · [SecurityConfig pha 1](https://github.com/vietsosad/DiagramIO_16/blob/v1.0-phase1/src/main/java/com/diagramio/config/SecurityConfig.java)

Luồng ghi đã bảo vệ dữ liệu bằng optimistic locking toàn sơ đồ với `@Version`. Lưu và khôi phục snapshot lấy khóa dòng, kiểm quyền và cập nhật trong transaction. Hạn chế nằm ở **phạm vi đọc và ghi**. Quyền và metadata thường được kiểm tra qua entity chứa cả JSON. Khi khôi phục, app đọc trạng thái hiện tại và snapshot đích, đưa dữ liệu trở lại PostgreSQL để sao lưu và cập nhật. Khi hai người cùng sửa hai node, khóa lạc quan vẫn so một version cho cả sơ đồ, khiến người gửi sau phải đọc lại và thử lại. Khi tiến trình API duy nhất dừng, client mất đường vào cho đến khi tiến trình khôi phục. [Adapter pha 1](https://github.com/vietsosad/DiagramIO_16/blob/v1.0-phase1/src/main/java/com/diagramio/infrastructure/diagram/DiagramRepositoryAdapter.java) · [Service phiên bản pha 1](https://github.com/vietsosad/DiagramIO_16/blob/v1.0-phase1/src/main/java/com/diagramio/domain/version/DiagramVersionService.java) · [Đánh giá M0](docs/pha-2/danh-gia-hien-trang.md)

## 3. Ưu tiên các vấn đề

| ID | Vấn đề | Nguyên nhân chính và căn cứ | Thuộc tính chất lượng | Mức độ quan trọng | Giải pháp |
|---|---|---|---|---|---|
| B1 | Đường đọc/ghi tốn CPU và băng thông CSDL | **Đã quan sát ở C0.** Danh sách nạp JSON, Hibernate đọc lại khi merge, snapshot vòng qua app. Câu đếm công khai chiếm 46% thời gian CSDL trong phép đo sức chứa M0. | Hiệu năng, sức chứa | Rất cao · tác động phần lớn API | Projection, index, ghi có điều kiện và sao chép trong DB |
| B2–B3 | Một lượt đọc lặp lại vẫn chạm DB. Cache có thể phục vụ version hoặc quyền cũ | **Đã quan sát** lượt đọc dư ở C0 và 409 sai ở triển khai B2 ban đầu. Rủi ro quyền cũ phát sinh khi đưa kết quả xác thực token vào cache. | Hiệu năng, nhất quán, bảo mật | Rất cao · đường đọc phổ biến và quyền truy cập | Cache có so version, ETag, đánh dấu đang đổi quyền trước ghi |
| B4 | Một tiến trình API dừng làm mất đường vào | **Rủi ro từ topology pha 1**, xác nhận bằng cấu hình một app. Bản mới có phép thử kill và restart. | Tính sẵn sàng, khả năng mở rộng | Cao · ảnh hưởng toàn bộ luồng truy cập | Nhiều API stateless sau Nginx, tắt êm và chuyển lưu lượng |
| B8 | Hai chỉnh sửa độc lập vẫn tranh version | **Rủi ro từ hợp đồng PUT**, xác nhận qua đối chứng W4 dùng cách PUT trước B8. | Độ trễ cộng tác, nhất quán | Cao · cụ thể với nghiệp vụ sơ đồ | PATCH theo phần tử, server sắp thứ tự, nhật ký và STOMP |
| B5 | Băm mật khẩu tranh CPU với API sơ đồ | **Đã quan sát** ở W5 khi tắt B5 trên cùng jar. Rủi ro thử sai nhiều lần được xác định từ giới hạn còn thiếu trong pha 1. | Độ tin cậy, bảo mật | Cao · có thể ảnh hưởng người dùng ngoài luồng đăng nhập | Rate limiting, bulkhead, refresh token theo họ |
| B6 | Một đợt export có thể làm chậm hoặc làm cạn heap API | **Từ yêu cầu pha 2**, kiểm chứng bằng đối chứng render đồng bộ ở W6. | Hiệu năng, độ tin cậy | Đáng kể · thao tác nặng có thể chặn nghiệp vụ chính | API bất đồng bộ, hàng đợi bền, worker độc lập |
| B7 | Lịch sử tăng theo số snapshot đầy đủ | **Đã quan sát** chi phí lưu trữ qua WH. Lợi ích khi mỗi bản chỉ khác rất ít còn giới hạn. | Hiệu quả lưu trữ, khả năng khôi phục | Đáng kể · tăng theo thời gian sử dụng | Tách metadata và nội dung bất biến, khử trùng lặp theo hash |

Nhóm ưu tiên B1 và B2–B3 vì tác động vào luồng thường xuyên nhất và có số liệu ở cả tầng HTTP lẫn CSDL. B4 giảm phạm vi ảnh hưởng của sự cố tiến trình. B8 làm rõ một vấn đề đặc thù của ứng dụng sơ đồ, có đối chứng theo cùng kịch bản. B5–B7 đánh giá thêm các tình huống tải hoặc dung lượng cụ thể. **Chưa có kết quả thực nghiệm** về tăng sức chứa khi mỗi API có máy riêng, ảnh hưởng export khi worker có CPU riêng, hay ngân sách BCrypt tùy chọn trên Kaggle. [Chẩn đoán M0](docs/pha-2/danh-gia-hien-trang.md) · [Kết quả và tiêu chí chất lượng](docs/pha-2/ket-qua.md#5-đánh-giá-theo-thuộc-tính-chất-lượng)

## 4. Phân tích các cải tiến

### 4.1. Đường truy cập dữ liệu (B1)

**Vấn đề và nguyên nhân.** Với danh sách 20 sơ đồ cỡ 50 KB, C0 gửi khoảng 1,16 MB từ PostgreSQL đến app mặc dù response chỉ có metadata. Controller pha 1 gọi lại service khi lấy tổng. Entity JPA mang cả `data`, nên đường kiểm quyền, phân trang và `saveAndFlush` khi ghi đều có thể kéo JSON lên JVM. Snapshot và restore dùng app để trung chuyển nội dung. Dữ liệu M0 và `EXPLAIN ANALYZE, BUFFERS` cho thấy truy vấn đếm công khai cũng là chi phí lớn, bên cạnh việc đọc JSON. [Bảng SQL C0](docs/pha-2/danh-gia-hien-trang.md#3-số-câu-sql-mỗi-request) · [Kế hoạch truy vấn trước/sau](docs/pha-2/ket-qua.md#35-kế-hoạch-thực-thi-explain-analyze-buffers)

**Lựa chọn và triển khai.** Nhóm giữ Repository và chọn JDBC có tham số cho sơ đồ, phiên bản. JPA tiếp tục phục vụ các bảng tài khoản, refresh token và link. Chiến thuật là giảm dữ liệu qua ranh giới app–DB và rút ngắn đường giao dịch. `DiagramAccessInfo` lấy metadata cho kiểm quyền, danh sách lấy projection và trả trang cùng tổng trong một câu lệnh. `LATERAL` giữ phép đếm riêng với top-N để tận dụng index, trong khi `count(*) OVER ()` phải xét tập khớp trước khi cắt trang. Nhóm giữ `page/size` và thêm thứ tự ổn định, index theo chủ, công khai và tìm tên. [ADR-0002](docs/adr/0002-toi-uu-truy-cap-du-lieu.md) · [Adapter sơ đồ](src/main/java/com/diagramio/infrastructure/diagram/DiagramRepositoryAdapter.java) · [Migration V4](src/main/resources/db/migration/V4__phase2_indexes.sql)

`PUT` dùng một `UPDATE … WHERE version = :expected RETURNING …` sau kiểm quyền. Ghi không khớp version trả 409. Lưu snapshot và restore khóa dòng rồi sao chép bằng SQL trong cùng transaction. Restore lấy metadata của đích, chụp bản sao lưu và dùng `UPDATE … FROM` để chép nội dung đích. Lượt đọc JSON còn lại ở restore là để trả nội dung cho client. B1 cũng tối ưu cách ghi JSON ra response, nên số đo C0–C1 bao gồm cả thay đổi qua API và thay đổi ở DB. [Quyền truy cập](src/main/java/com/diagramio/domain/access/DiagramAccess.java) · [Service phiên bản](src/main/java/com/diagramio/domain/version/DiagramVersionService.java) · [Adapter phiên bản](src/main/java/com/diagramio/infrastructure/version/DiagramVersionRepositoryAdapter.java) · [RawJsonSerializer](src/main/java/com/diagramio/api/RawJsonSerializer.java)

| Phép đo | Trước | Sau | Diễn giải |
|---|---:|---:|---|
| E2E, danh sách 20 sơ đồ, SQL / lần chở `data` | 4 / 21 | 1 / 0 | C0 → mã hiện tại, tắt cache |
| E2E, cập nhật của chủ, SQL / lần chở `data` | 3 / 3 | 2 / 1 | Chỉ gửi nội dung mới vào DB |
| E2E, lưu phiên bản, SQL / lần chở `data` | 4 / 2 | 2 / 1 | Nội dung còn đi lên để trả response |
| E2E, khôi phục, SQL / lần chở `data` | 6 / 4 | 4 / 1 | Backup và chép nội dung ở DB |
| Kaggle `b12`, W2 200 req/s, p95 | 100,8 ms | **9,0 ms** | C0 → C1, giảm 91% ở tải này |
| Kaggle `b12`, W2 200 req/s, CPU PostgreSQL | 1,12 nhân | **0,26 nhân** | Giảm khoảng 77% |
| Kaggle `b12`, W2, sức chứa theo SLO | 200 req/s | **800 req/s** | Gấp 4, bộ tạo tải bắt đầu sát trần ở các bậc cao |

P95 100,8 ms của C0 đến từ bài chạy cố định 200 req/s. Sức chứa 200 req/s lấy từ bài tăng bậc riêng, với cửa sổ đo ngắn hơn ở mỗi bậc. [CSV phiên B1/B2](bench/results/20261126-144513-b12/summary.csv) · [Test đếm SQL hiện tại](src/test/java/com/diagramio/e2e/SqlPerRequestE2eTest.java)

**Đánh đổi và kết luận.** SQL đặc thù PostgreSQL và index làm tăng trách nhiệm bảo trì adapter. `OFFSET` trang sâu và đếm chính xác vẫn có chi phí. Việc loại các lượt tải JSON và truy vấn thừa được kiểm chứng bằng E2E lẫn số liệu PostgreSQL. Riêng W3, B1 giảm SQL/request khoảng 31%, dưới mục tiêu 50%. Mức giảm 70% ở lượt cuối thuộc về tổ hợp cải tiến. [ADR-0002](docs/adr/0002-toi-uu-truy-cap-du-lieu.md) · [Đánh giá QA-P2](docs/pha-2/ket-qua.md#5-đánh-giá-theo-thuộc-tính-chất-lượng)

### 4.2. Cache và quyền truy cập (B2–B3)

**Vấn đề và nguyên nhân.** Projection giảm giá của mỗi truy vấn, nhưng sơ đồ nóng vẫn bị đọc lại và request qua link vẫn cần tra token. Cache sơ đồ tạo rủi ro cạnh tranh giữa đọc chậm và ghi mới. Nếu chỉ xóa key khi ghi, một lần đọc bắt đầu trước commit có thể nạp lại bản cũ sau khi key đã bị xóa. Với quyền chia sẻ, ngay cả một cửa sổ ngắn giữ bản dương cũ cũng có thể cho phép truy cập sau khi chủ thu hồi. [ADR-0003](docs/adr/0003-cache-hai-tang-etag.md) · [ADR-0004](docs/adr/0004-cache-token-chia-se.md)

**Lựa chọn và triển khai.** Nhóm dùng Decorator quanh repository port để domain tiếp tục gọi cùng interface. Với sơ đồ, Caffeine là L1 của từng JVM và Redis là L2 dùng chung. PostgreSQL quyết định lần ghi. Sau commit, cache nhận bản mới theo version và gửi thông báo vô hiệu hóa bản cũ. Sàn version, tombstone và epoch chặn việc nạp lại bản cũ. Lỗi lệnh Redis tạm tắt L2, còn mất heartbeat của kênh pub/sub khiến L1 bị bỏ. `If-None-Match` có thể trả 304 sau khi kiểm tra quyền. Cấu hình một instance có thể dùng `local`. Cụm dùng `two-level` hoặc `redis` để đồng bộ. [CacheConfig](src/main/java/com/diagramio/config/CacheConfig.java) · [CachingDiagramRepository](src/main/java/com/diagramio/infrastructure/cache/CachingDiagramRepository.java) · [DiagramCache](src/main/java/com/diagramio/infrastructure/cache/DiagramCache.java) · [ConditionalRequests](src/main/java/com/diagramio/api/ConditionalRequests.java)

Với link chia sẻ, nhóm dùng Redis làm cache chung trong cụm, tránh dựa vào thông báo hủy một bản dương đã nằm trong JVM khác. Cache tra theo SHA-256 của token. Repository đặt dấu **đang đổi** trước khi đổi role hoặc thu hồi. Trong lúc có dấu, lookup về DB và lần đọc cũ bị chặn nạp lại quyền vào cache. Key được dọn sau commit. Khi không thể ghi dấu, yêu cầu thay đổi trả 503 và dữ liệu quyền vẫn ở trạng thái trước yêu cầu. So với TTL ngắn hoặc chỉ xóa sau commit, cơ chế này xử lý được lần nạp lại bắt đầu trước khi đổi quyền. [CachingShareRepository](src/main/java/com/diagramio/infrastructure/cache/CachingShareRepository.java) · [RedisShareTokenStore](src/main/java/com/diagramio/infrastructure/cache/RedisShareTokenStore.java)

| Đối chứng | Trước | Sau | Kết quả |
|---|---:|---:|---|
| `b12`, W2 400 req/s, C1 → C2 (L1) | 1,49 SQL/request, p95 12,8 ms | **0,87** SQL/request, p95 13,7 ms | SQL giảm 42%, p95 gần mức cũ |
| `b3`, W2 400 req/s, C3 → C3b3 (bật cache token) | 0,82 SQL/request, p95 14,0 ms | **0,66** SQL/request, p95 16,5 ms | SQL giảm khoảng 20%, 80% lookup token trúng cache |
| `b12`, W1 ghi nhiều, C2 → C3 | 1.156 req/s | 950 req/s | Thêm L2 cho một JVM làm throughput giảm khoảng 18% trong phiên này |
| E2E, hiệu lực thu hồi giữa hai API | Pha 1 chỉ chạy một API, tra DB | Yêu cầu đầu tiên ở B sau khi thu hồi ở A bị từ chối | Kiểm thêm đổi role, Redis lỗi và đóng kết nối STOMP qua link đã thu hồi |

Phiên `b12` từng ghi nhận **6 lần 409 sai** ở C3. Sau bản sửa sàn version và để UPDATE có điều kiện quyết định ở DB, lượt đo lại `b3` ghi nhận **0 lần 409 trong 28 lượt**. Hai phiên có warm-up và cách gửi ETag khác nhau. Số đo lại và test cạnh tranh xác nhận hành vi đã sửa trong các kịch bản đã kiểm, còn chênh lệch p95 giữa hai phiên chịu ảnh hưởng của bộ đo và máy ảo. [Kết quả và nguyên nhân 409](docs/pha-2/ket-qua.md#6-sự-cố-phát-hiện-trong-phiên-đo-và-cách-đã-sửa) · [CSV b3](bench/results/20261127-152353-b3/summary.csv) · [TwoInstanceCacheE2eTest](src/test/java/com/diagramio/e2e/TwoInstanceCacheE2eTest.java)

**Đánh đổi và kết luận.** Cache giảm tải PostgreSQL nhiều hơn mức cải thiện p95 W2 tại tải cố định. L2 thêm serialization, một chặng mạng và công việc đồng bộ sau ghi. L1 dùng heap ở mỗi JVM. Khi Redis lỗi, đọc token có đường về DB, còn thao tác đổi quyền có thể tạm thời không thực hiện được. Đây là đánh đổi giữa tính sẵn sàng của thao tác quản lý quyền và hiệu lực của một lần thu hồi được xác nhận. [Phân tích B2–B3](docs/pha-2/ket-qua.md#7-b3-và-đo-lại-c2-c3-phiên-b3) · [Rà soát giới hạn cache và request](docs/adr/0005-ra-soat-gia-co-sau-b3.md)

### 4.3. Sẵn sàng khi lỗi tiến trình (B4)

**Vấn đề và nguyên nhân.** Mất API duy nhất trong pha 1 làm mất toàn bộ đường truy cập, dù PostgreSQL có thể vẫn sẵn sàng. Khi thêm bản sao, việc thử lại yêu cầu đã đến backend tạo rủi ro lặp nghiệp vụ như tạo hai snapshot. Cùng lúc, cache cục bộ có thể lệch giữa các bản sao. Kiến trúc đã xác thực stateless nên nhóm có thể nhân bản API và dùng B2–B3 để xử lý trạng thái dùng chung. [ADR-0006](docs/adr/0006-mo-rong-ngang-san-sang.md)

**Lựa chọn và triển khai.** Nhóm chọn reverse proxy Nginx với `least_conn`, phát hiện lỗi thụ động và upstream riêng không keepalive cho POST/PATCH. Hai phương thức này có thể chuyển sang instance khác khi chưa gửi được request và không được bật retry sau khi request đã gửi tới upstream. Phương án DNS round-robin thiếu khả năng loại instance hỏng ngay trên đường request. Idempotency key là phương án cho retry nghiệp vụ, cần thay đổi hợp đồng và lưu trạng thái nhận request. [Cấu hình Nginx](deploy/nginx/http.conf) · [Cấu hình retry](deploy/nginx/server.conf) · [Compose nhiều instance](docker-compose.scale.yml)

Khi restart có kế hoạch, script đánh dấu instance `down`, reload và chờ worker Nginx cũ thoát rồi mới yêu cầu tiến trình dừng. App báo mất readiness, đóng cổng nghe và cho request còn chạy hoàn tất. Script chờ readiness rồi chờ thêm 60 giây cho warm-up trước khi rút instance tiếp theo. Readiness phản ánh instance, vì đưa một phụ thuộc chung vào probe có thể loại mọi API khỏi cân bằng tải cùng lúc. [Rolling restart](deploy/rolling-restart.sh) · [ShutdownConfig](src/main/java/com/diagramio/config/ShutdownConfig.java) · [NginxFailoverE2eTest](src/test/java/com/diagramio/e2e/NginxFailoverE2eTest.java)

| Kịch bản | Mốc đối chứng | Quan sát sau B4 |
|---|---|---|
| Một API chết ở 400 req/s, lượt `final` W7 | Pha 1 mất đường vào theo topology. Chưa có W7 định lượng trên C0. | Cf3h: **1 và 2 POST lỗi 5xx** trên 48.205 và 47.947 request trong cửa sổ sự cố. Ổn định lại **1 và 4 giây**. |
| Restart cuốn chiếu ở 400 req/s, lượt `final` W7r | Ba JVM chung 3 vCPU, đã bận 96–100% trước sự cố | **0 lỗi 5xx trong cửa sổ đo** ở hai lượt. p99 đỉnh **5,0 và 13,0 giây**. Cả lượt cuốn chiếu kết thúc sau cửa sổ 420 giây. |
| Sức chứa W2 khi chia nguyên 3 vCPU, 2 GB heap, phiên `b4` | Một API sau Nginx: 800 và 700 req/s | Ba API: 600 và 700 req/s, mỗi API còn 682 MB heap. |

**Đánh đổi và kết luận.** W7 đạt mục tiêu lỗi dưới 1% và ổn định lại dưới 10 giây với một lỗi tiến trình. Nhiều JVM trên một máy chia sẻ CPU, mỗi JVM có JIT, GC và L1 riêng. Phiên `b4` phát hiện chi phí GC do chia nhỏ heap và độ trễ PUT do Nginx ghi body ra file tạm. Bản hiện tại cấp heap theo instance, giữ body hợp lệ trong bộ đệm và giãn restart. W7r cuối vẫn thiếu CPU cho JVM mới, vì vậy mục tiêu mở rộng thông lượng trên một máy chưa đạt. PostgreSQL và Nginx trong cấu hình mẫu vẫn là điểm lỗi chung. [Phiên b4](bench/results/20261128-050730-b4/report.md) · [Lỗi và sửa cấu hình](docs/pha-2/ket-qua.md#84-ba-chỗ-phải-sửa-và-cách-đã-sửa) · [W7/W7r lượt cuối](docs/pha-2/ket-qua.md#133-sẵn-sàng-trên-3-instance-w7-w7r)

### 4.4. Cộng tác trên cùng sơ đồ (B8)

**Vấn đề và nguyên nhân.** Một người đổi nhãn node A, người khác di chuyển node B. Với GET → PUT, cả hai gửi lại cả sơ đồ với cùng version. Một lần ghi thành công, lần còn lại trả 409 và client phải tải lại. Optimistic locking bảo vệ khỏi ghi đè, nhưng phạm vi xung đột lớn hơn phạm vi các chỉnh sửa. Các user khác cũng phải hỏi lại sơ đồ để thấy cập nhật. [ADR-0010](docs/adr/0010-cong-tac-theo-thao-tac.md) · [Kịch bản W4](bench/k6/collab.js)

**Lựa chọn.** Nhóm chọn server sắp thứ tự theo từng sơ đồ. Thao tác trên các phần tử độc lập có thể được áp lần lượt lên bản mới nhất. OT hoặc CRDT phù hợp hơn nếu phải hỗ trợ chỉnh sửa offline hay hợp nhất chuỗi ký tự, với chi phí metadata và logic phía client. HTTP PATCH giữ đường ghi, xác thực và trả kết quả từng thao tác. STOMP đẩy sự kiện đến subscriber. Nhật ký cùng transaction cho phép client bắt kịp khi mất thông báo Redis. [Các phương án trong ADR-0010](docs/adr/0010-cong-tac-theo-thao-tac.md#các-phương-án-đã-cân-nhắc)

```mermaid
sequenceDiagram
    participant A as Client A
    participant S as API
    participant P as PostgreSQL
    participant B as Client B
    Note over A,B: Trước B8, hai client đọc cùng version rồi PUT cả JSON. Lần ghi sau nhận 409.
    B->>S: STOMP SUBSCRIBE có quyền VIEW
    A->>S: PATCH content với baseVersion và các thao tác
    S->>P: Khóa dòng, kiểm EDIT và đọc nội dung mới nhất
    S->>S: DiagramEditor áp thao tác hợp lệ
    S->>P: Ghi version mới và diagram_ops, rồi commit
    S-->>A: Version, thao tác đã áp và thao tác bị từ chối
    S-->>B: Sự kiện sau commit, qua Redis nếu khác instance
    opt Client phát hiện thiếu version
        B->>S: GET ops?since=version
        S-->>B: Nhật ký liên tục hoặc 410 để tải lại
    end
```

**Triển khai và nhất quán.** `baseVersion` cũ được áp lên trạng thái hiện tại khi thao tác còn hợp lệ. Version tương lai trả 409. Một batch không áp được thao tác nào giữ nguyên version. Lock, ghi nội dung và ghi log là một transaction. Sau commit, `DiagramEventBus` phát sự kiện qua hàng đợi có giới hạn. Lượt `b8` phát hiện sự kiện nội bộ có thể vượt sự kiện từ Redis của version liền trước. Bản `v2.8.1` thêm `EventSequencer`, chờ version thiếu tối đa 100 ms rồi cho client bắt kịp từ log. Quyền của phiên đang mở được kiểm tra lại khi đổi quyền hoặc nội dung, và theo tuổi lần kiểm tra khi nhận sự kiện. [CollaborationService](src/main/java/com/diagramio/domain/collab/CollaborationService.java) · [EventSequencer](src/main/java/com/diagramio/infrastructure/collab/EventSequencer.java) · [LiveSessions](src/main/java/com/diagramio/infrastructure/security/LiveSessions.java)

| W4, 20 người trên một sơ đồ khoảng 50 KB | C7 · GET/PUT, 1 API | C8 · PATCH/STOMP, 1 API |
|---|---:|---:|
| Chỉnh sửa hoàn tất mỗi giây | 7,2 | **19,9** |
| HTTP 409 trên số lần ghi | 88,3% | **0%** |
| p95 lan truyền đến người sửa khác | 2.685 ms | **68 ms** |
| Byte gửi mỗi chỉnh sửa | Khoảng 417 KB | **117 B** |

![W4, tỷ lệ 409 và p95 lan truyền trước và sau B8](docs/images/phase2-w4-collaboration.svg)

Hai cấu hình W4 được đo trong cùng phiên `b8`. C7 dùng phiên bản ngay trước B8, chạy GET/PUT và retry, có client k6 sát trần CPU. Mức 7,2 lần/giây và 2.685 ms phản ánh toàn bộ kịch bản client–server, gồm đọc lại, retry và polling. Ở lượt cuối, Cf3h cho **0% 409, p95 47 ms và không có version hụt/sai thứ tự** khi 20 người sửa. Ở 50 người, p95 lan truyền lên **232 ms**, vượt mục tiêu 200 ms. Đây là hai kịch bản của cùng lượt cuối. [CSV b8](bench/results/20261213-044756-b8/summary.csv) · [W4 lượt cuối](docs/pha-2/ket-qua.md#134-w4-kiểm-tra-lại-thứ-tự-sự-kiện-trên-3-instance) · [Test thứ tự hai instance](src/test/java/com/diagramio/e2e/CollaborationOrderingE2eTest.java)

**Đánh đổi và kết luận.** B8 thu hẹp xung đột và giảm dữ liệu trên mạng ở kịch bản đã đo. PostgreSQL vẫn khóa một dòng cho mỗi batch và app vẫn đọc, ghi lại cả nội dung. Khi tăng từ 20 lên 50 người, thời gian chờ khóa tăng mạnh trong `b8` dù thời gian ghi `diagram_ops` gần như giữ nguyên. Nhiều API giúp phục vụ nhiều sơ đồ, còn một sơ đồ nóng tiếp tục bị giới hạn bởi đường ghi tuần tự. [Chẩn đoán khóa dòng ở W4](docs/pha-2/ket-qua.md#124-phiên-kaggle-b8)

### 4.5. Bảo vệ tài nguyên đăng nhập (B5)

**Vấn đề và nguyên nhân.** BCrypt được thiết kế tốn CPU. Khi nhiều request đăng nhập cùng lúc, phép băm tranh CPU với thao tác sơ đồ trong cùng JVM. Đối chứng W5 dùng cùng một jar với biện pháp B5 tắt để kiểm chứng. Bảo vệ theo địa chỉ giúp từ chối sớm, còn theo email giúp giới hạn số lần kiểm mật khẩu sai cho cùng một tài khoản. [ADR-0007](docs/adr/0007-bao-ve-dang-nhap.md) · [Phiên W5](bench/results/20261201-131556-b5/report.md)

**Lựa chọn và triển khai.** Nhóm dùng token bucket theo địa chỉ trước filter JWT và theo email trong `AuthService`. Địa chỉ chỉ được lấy từ header chuyển tiếp khi peer thuộc proxy tin cậy. Redis chia sẻ bucket giữa các instance và có giới hạn cục bộ khi gặp sự cố. Bulkhead bọc `PasswordHasher` để giới hạn số phép băm đồng thời. API trả 429 khi vượt rate limit và 503 khi không vào được bulkhead đúng hạn, kèm `Retry-After`. So với giới hạn theo địa chỉ đơn lẻ, kết hợp hai khóa bao phủ cả nhiều lần thử trên cùng tài khoản từ nhiều địa chỉ. Refresh token được lưu dưới dạng hash và luân chuyển theo họ. Khi phát hiện dùng lại token đã xoay, hệ thống thu hồi cả họ trước khi trả 401. [RateLimitFilter](src/main/java/com/diagramio/infrastructure/security/RateLimitFilter.java) · [BoundedPasswordHasher](src/main/java/com/diagramio/infrastructure/security/BoundedPasswordHasher.java) · [AuthService](src/main/java/com/diagramio/domain/auth/AuthService.java) · [Migration V5](src/main/resources/db/migration/V5__refresh_token_family.sql)

| W5, W2 400 req/s và tải đăng nhập 100 lần/s trong 60 giây | B5 tắt | B5 bật, bulkhead 1 |
|---|---:|---:|
| p95 W2 trước → trong cửa sổ tải đăng nhập | 14,6 → **10.478 ms** | 15,7 → **31,3 ms** |
| Lỗi W2 trong cửa sổ | 0,51% | **0%** |
| Iteration W2 không gửi được | 20.386 | 128 |
| Lần sai được kiểm tra trên mỗi tài khoản bị dò trong phép thử | 26,8 | **5** |

Các số p95 trong bảng gộp p95 theo ô 10 giây rồi lấy trung vị qua hai lượt, để một đỉnh trước bão ít chi phối phép so sánh. CSV lưu thêm p95 theo cả cửa sổ 60 giây. Ở đối chứng tắt B5, k6 không phát đủ số lần đăng nhập đặt trước do nhiều VU đang chờ phản hồi. [Cách tổng hợp W5](docs/pha-2/ket-qua.md#92-w5-các-endpoint-khác-trong-lúc-bão-qa-r1)

**Đánh đổi và kết luận.** B5 giữ API sơ đồ phục vụ được ở W5 dù p95 vẫn tăng khoảng gấp đôi, vượt mục tiêu tăng tối đa 20%. Khoảng 21% lượt đăng nhập bằng thông tin hợp lệ nhận HTTP 200 trong cấu hình bulkhead 1. Bulkhead 2 tăng tỷ lệ này lên khoảng 35% và đẩy p95 W2 trong bão lên 45,4 ms. Giới hạn CPU theo tỷ lệ cũng đã có trong `v2.9-b5r`, mặc định tắt. **Chưa có kết quả thực nghiệm Kaggle** cho các mức ngân sách CPU này. Ma trận `b5r` đã định nghĩa đối chứng B5, ba mức ngân sách và cùng workload W5. [CSV b5](bench/results/20261201-131556-b5/summary.csv) · [AuthE2eTest](src/test/java/com/diagramio/e2e/AuthE2eTest.java) · [Ma trận b5r](bench/kaggle/run_matrix.sh) · [Cấu hình mặc định](src/main/resources/application.yml)

### 4.6. Xuất sơ đồ qua hàng đợi (B6)

**Vấn đề và nguyên nhân.** Export là nghiệp vụ bổ sung của pha 2. Cấu hình đồng bộ dựng làm đối chứng đưa render PNG lớn vào request thread và chung heap với API. Khi 30 yêu cầu tới trong 10 giây, nhiều tác vụ đồng thời giữ mô hình sơ đồ, ảnh raster và buffer. Phiên `b6` ghi nhận API hết heap 2 GB ở chế độ đồng bộ. [ADR-0008](docs/adr/0008-xuat-so-do-bat-dong-bo.md) · [Đối chứng W6](docs/pha-2/ket-qua.md#10-b6-xuất-sơ-đồ-qua-hàng-đợi-phiên-b6)

**Lựa chọn và triển khai.** Nhóm dùng queue-based load leveling và async request–reply. So với thread pool trong API, tiến trình worker có heap riêng và có thể được cấp tài nguyên độc lập. PostgreSQL giữ job và ảnh chụp dữ liệu lúc yêu cầu trong một `INSERT … SELECT`. Tận dụng DB đang có giúp tránh ghi kép giữa DB và broker riêng. API trả 202 kèm địa chỉ tra trạng thái. Worker cùng jar, profile `worker`, claim bằng `FOR UPDATE SKIP LOCKED` với lease 60 giây, nhả kết nối rồi render. Khi ghi kết quả, số lần thử phải trùng với lượt đã claim, ngăn worker cũ ghi đè sau khi hết lease. `LISTEN/NOTIFY` giảm thời gian chờ và poll định kỳ giữ cơ chế lấy việc khi lỡ thông báo. API kiểm lại quyền khi đọc job hay tải file. [ExportService](src/main/java/com/diagramio/domain/export/ExportService.java) · [JdbcExportJobRepository](src/main/java/com/diagramio/infrastructure/export/JdbcExportJobRepository.java) · [ExportWorker](src/main/java/com/diagramio/infrastructure/export/ExportWorker.java)

| W6, 30 yêu cầu PNG sơ đồ lớn, API nền 400 req/s | C6s · render đồng bộ | C6 · 1 worker, `nice 10` |
|---|---:|---:|
| p95 W2 trong đợt xuất | 238,3 ms | **17,9 ms** |
| Số file theo hai lần lặp | 24/30 và 17/30 | **30/30 và 30/30** |
| Hệ quả quan sát | API hết heap ở lượt đo | API tiếp tục phục vụ, p95 tăng 64% so với trước đợt xuất |

![W6, p95 của API trong đợt xuất và tổng số file trả được](docs/images/phase2-w6-export.svg)

W6k giết một worker lúc đang vẽ. Worker còn lại lấy lại job hết lease và hoàn thành cả 30 file ở mỗi lượt. Job bị ảnh hưởng mất khoảng 62 giây. `b6r` đo lại trên CPU dùng chung với các mức ưu tiên. Một worker SCHED_IDLE có mức tăng p95 tổng hợp 29% và chỉ đạt ngưỡng ở một trong hai lượt. Hai worker SCHED_IDLE tăng 84%. Các cấu hình đều xuất đủ file. [CSV b6](bench/results/20261205-132054-b6/summary.csv) · [CSV b6r](bench/results/20261214-124227-b6r/summary.csv) · [ExportWorkerProcessE2eTest](src/test/java/com/diagramio/e2e/ExportWorkerProcessE2eTest.java)

**Đánh đổi và kết luận.** Hàng đợi tách heap và thời gian thực thi khỏi request, khôi phục được việc dở dang, đổi lại là chờ job, polling, lưu dữ liệu tạm và tranh CPU nếu vẫn đặt chung máy. QA-P4 đạt về hoàn tất job, chưa đạt ổn định về giới hạn p95. **Chưa có kết quả thực nghiệm** khi worker chạy trên CPU riêng. Phép đo tiếp theo có thể giữ nguyên W6, giữ CPU của API cố định và cấp worker một cpuset riêng, rồi đo p95 trước/trong đợt, số file, thời gian chờ job và iteration bị bỏ. [Phân tích tranh CPU](docs/pha-2/ket-qua.md#105-vì-sao-bản-hàng-đợi-vẫn-làm-p95-tăng-64) · [Đo lại SCHED_IDLE](docs/pha-2/ket-qua.md#107-đo-lại-với-sched_idle-ma-trận-b6r-tùy-chọn)

### 4.7. Lưu lịch sử theo nội dung (B7)

**Vấn đề và lựa chọn.** B1 chuyển việc sao chép vào DB, nhưng mỗi snapshot trước B7 vẫn giữ một bản đầy đủ. Khôi phục có thể sinh thêm nội dung đã tồn tại. Nhóm chọn khử trùng lặp nguyên khối theo từng sơ đồ. Delta có thể tiết kiệm cả khi các bản chỉ khác vài node, nhưng tăng chi phí dựng lại và khôi phục, có thể mất đường chép trực tiếp của B1. Phạm vi theo sơ đồ giúp tránh chia sẻ trạng thái lưu trữ giữa chủ thể khác nhau. [ADR-0009](docs/adr/0009-luu-phien-ban-theo-noi-dung.md)

**Triển khai.** V7 tách nội dung bất biến vào `diagram_contents` với khóa `(diagram_id, hash)`. `diagram_versions` giữ metadata và tham chiếu nội dung. Snapshot dùng một câu lệnh với CTE và `ON CONFLICT DO NOTHING`. Restore lấy nội dung cùng hash ngay trong giao dịch. Phiên `b7` phát hiện đường dự phòng phải băm JSON cũ trong DB lúc giữ khóa, làm p95 lưu snapshot W3 tăng **47,0 → 60,2 ms**. V8 tính sẵn hash cho dòng cũ và đặt `content_hash NOT NULL`. Các lần ghi nội dung mới lưu hash cùng JSON, còn restore dùng lại hash của snapshot. p95 sau V8 ở lượt cuối là 50,9 ms, một quan sát khác phiên nên chỉ dùng đối chiếu xu hướng. [Migration V7](src/main/resources/db/migration/V7__version_contents.sql) · [Migration V8](src/main/resources/db/migration/V8__diagram_content_hash_not_null.sql) · [ContentHash](src/main/java/com/diagramio/infrastructure/diagram/ContentHash.java)

| WH, Kaggle b7 · 1.000 sơ đồ × 50 vòng sửa khoảng 2% node, khôi phục mỗi 5 vòng | C6 · snapshot đầy đủ | C7 · theo hash, pglz | C7z · theo hash, LZ4 |
|---|---:|---:|---:|
| Tăng dung lượng của hai bảng lịch sử | 550,7 MB | **468,0 MB** | 548,3 MB |
| Chênh lệch so với C6 | — | **−15,0%** | −0,4% |

**Đánh đổi và kết luận.** C7 dùng lại nội dung cho khoảng 9.000 bản sao lưu trong 59.000 phiên bản phát sinh. Các phiên bản khác nhau dù chỉ một node vẫn cần khối nội dung riêng. Kết quả **chưa đạt mục tiêu giảm 50%** của WH. V7 cũng làm dung lượng lịch sử có sẵn tăng từ 604,7 lên 650,3 MB trên dữ liệu mẫu vì chi phí bảng và index. Cần dùng đúng workload khi nêu lợi ích. Lượt cuối ghi nhận mức giảm byte mỗi phiên bản thêm vào 31–45% trên W1–W3, các kịch bản có tỷ lệ lặp khác WH. [CSV b7](bench/results/20261207-201055-b7/summary.csv) · [Kết quả dung lượng và migration](docs/pha-2/ket-qua.md#11-b7-lưu-phiên-bản-theo-nội-dung) · [VersionContentStorageTest](src/test/java/com/diagramio/infrastructure/VersionContentStorageTest.java)

## 5. Kiến trúc pha 2

```mermaid
flowchart LR
    Client["Client API / STOMP"] <-->|"REST và WebSocket"| N["Nginx"]
    N <-->|"REST và WebSocket"| A["API instance A"]
    N <-->|"REST và WebSocket"| B["API instance B, C"]
    A <-->|"Cache, bucket, pub/sub"| R[("Redis")]
    B <-->|"Cache, bucket, pub/sub"| R
    A -->|"Port qua adapter SQL/JPA"| P[("PostgreSQL: dữ liệu, lịch sử, ops, export_jobs")]
    B -->|"Port qua adapter SQL/JPA"| P
    W["Worker export: cùng jar, profile worker"] <-->|"Claim, lease, kết quả và NOTIFY"| P
```

Sơ đồ mô tả bố trí nhiều instance trong Compose. Mỗi API vẫn giữ các tầng của pha 1. Các bản sao có L1 riêng và dùng chung Redis cho L2, token chia sẻ, rate limit và kênh sự kiện. PostgreSQL giữ trạng thái có thẩm quyền. Worker dùng cùng artifact, chạy ngoài tiến trình HTTP và trao đổi qua PostgreSQL. Cổng quản trị của API chỉ bind loopback, phục vụ probe và số liệu. [Kiến trúc chi tiết](docs/pha-2/kien-truc.md) · [Compose cơ sở](docker-compose.yml) · [Compose nhiều instance](docker-compose.scale.yml) · [Profile worker](src/main/resources/application-worker.yml)

| Khía cạnh | Pha 1 | Pha 2 | Ý nghĩa |
|---|---|---|---|
| Kiểu kiến trúc | Monolith phân tầng | Monolith phân tầng theo mô-đun nghiệp vụ, thêm vai trò worker và bản sao API | Ranh giới nghiệp vụ vẫn dùng chung domain, port và schema |
| Truy cập dữ liệu | Spring Data JPA cho thực thể chứa JSON | SQL cho sơ đồ, lịch sử, log, export, JPA cho các bảng còn lại | Giảm cột đọc, rút ngắn đường ghi và đặt giao dịch sát dữ liệu |
| Đường đọc và quyền | PostgreSQL phục vụ trực tiếp | Cache có version, Redis dùng chung, ETag, dấu đang đổi quyền | Giảm truy vấn và giữ quy tắc thu hồi trong cụm |
| Dừng và phục hồi | Một API | Nginx, nhiều API, readiness và graceful shutdown | Giảm phạm vi ảnh hưởng của lỗi tiến trình |
| Chỉnh sửa và lưu lịch sử | PUT toàn sơ đồ, snapshot đầy đủ | Thêm PATCH theo phần tử, log liên tục, snapshot tham chiếu nội dung | Giảm tranh chấp độc lập và dung lượng khi nội dung lặp |
| Tác vụ nặng | Băm mật khẩu chung tài nguyên API | Rate limit và bulkhead. Export chạy qua hàng đợi và worker | Giới hạn số phép băm đồng thời và tách đường thực thi export |

**Phân loại quyết định.** Monolith phân tầng là **kiểu kiến trúc**. Repository và Decorator là **mẫu thiết kế** thể hiện qua port và adapter. Async request–reply với worker nhận việc là **mẫu tương tác và bố trí xử lý**. Projection, cache có version, giới hạn tài nguyên, phát hiện lỗi và tắt êm là **chiến thuật kiến trúc**. Spring Boot, PostgreSQL, Redis, Caffeine, Nginx và STOMP là **công nghệ hoặc giao thức hiện thực**. Khả năng thay đổi và kiểm thử được bảo vệ bằng domain độc lập framework và `ArchitectureTest`. QA này được đánh giá bằng ràng buộc mã và test, chưa có phép đo công sức thay đổi tính năng. [ArchitectureTest](src/test/java/com/diagramio/ArchitectureTest.java) · [Tổng hợp ADR](docs/pha-2/ket-qua.md)

Các đường ghi phối hợp quanh commit. PUT và restore cập nhật version trong DB, cache mới phản ánh kết quả sau commit và subscriber nhận sự kiện thay nội dung. PATCH ghi cả nội dung lẫn log rồi mới phát sự kiện. Điều này cho phép khôi phục khi bỏ lỡ pub/sub. PostgreSQL, Nginx và nguồn tài nguyên máy vẫn tạo giới hạn chung. Khi cache bị vô hiệu hóa hoặc worker tăng tải, PostgreSQL và CPU cần đủ dư để gánh đường dự phòng. [AfterCommit](src/main/java/com/diagramio/infrastructure/cache/AfterCommit.java) · [DiagramEventBus](src/main/java/com/diagramio/infrastructure/collab/DiagramEventBus.java) · [ADR-0006](docs/adr/0006-mo-rong-ngang-san-sang.md)

## 6. Phương pháp thực nghiệm

| Thành phần | Điều kiện thực tế của lượt tổng cuối |
|---|---|
| Máy và phân CPU | Kaggle CPU, Ubuntu 24.04.5 LTS, Intel Xeon 2,20 GHz, 4 vCPU từ 2 nhân có SMT, RAM 31 GiB. App, PostgreSQL, Redis và Nginx ở CPU 0–2. k6 và bộ thu số liệu ở CPU 3, chia một nhân vật lý với hệ thống được đo. |
| Phiên bản | Temurin 21.0.13.1, PostgreSQL 16.16, k6 2.3.0, Redis 7.4.12, Nginx 1.30.9, async-profiler 4.6. Spring Boot 3.4.5. |
| CSDL và cache | PostgreSQL `shared_buffers` khoảng 5 GiB, `max_connections=200`, `jit=off`, `synchronous_commit=on`, bật `pg_stat_statements`. Redis giới hạn 2 GiB, `volatile-lru`, tắt lưu snapshot Redis. |
| Dữ liệu | Seed `20261123`, 2.000 user (200 user hoạt động trong bộ dữ liệu kiểm thử), 50.000 sơ đồ, 148.345 phiên bản, 20.000 link, 5.112 sơ đồ công khai. Khoảng 80% cỡ 5 KB, 18% cỡ 50 KB, 2% cỡ 0,5–1,5 MB. Template được sao và nạp bộ đệm trước lượt. Template Cf chạy migrate trên cùng nguồn seed. |
| App | C0 chạy trực tiếp, Cf sau Nginx có cache hai tầng. Cả hai có 1 JVM G1, heap 2 GiB, pool 12. Cf3h có 3 JVM, heap 2 GiB và pool 4 mỗi JVM, dùng cho W4/W7/W7r. Cấu hình heap benchmark khác giới hạn container ở Compose. |
| Thời lượng và số lần | Cấu hình chạy xen kẽ, 2 lượt, warm-up 180 giây. Phần đo tải cố định thông thường 180 giây, W7r 420 giây. Phép đo sức chứa áp các bậc tải riêng. Lượt profiler chạy riêng khỏi số tổng hợp. |

[Môi trường thực tế](bench/results/20261213-135759-final/env.txt) · [Manifest dữ liệu](bench/results/20261213-135759-final/manifest.json) · [Cấu hình app](bench/results/20261213-135759-final/configs.txt) · [POM](pom.xml)

| Kịch bản | Tải, dữ liệu và phép đo |
|---|---|
| W1 | Mô hình đóng, 50 VU ở lượt cuối, lặp chuỗi tạo–sửa–lưu–khôi phục–chia sẻ–mở link. Đo throughput và p95 với tải thiên ghi. |
| W2 / W3 | Mô hình mở, W2 khoảng 85% đọc và 15% ghi, chọn sơ đồ theo độ phổ biến. W3 chỉ dùng sơ đồ lớn. Lượt cuối đo cố định 400 và 20 req/s tương ứng, kèm phép tăng bậc. |
| W4 | 20 hoặc 50 người sửa cùng sơ đồ khoảng 50 KB, mỗi người một node, trung bình một lần/giây. Đo 409, chỉnh sửa hoàn tất, p95 lan truyền và version hụt/sai thứ tự. |
| W5 / W6 | W2 nền 400 req/s. W5 thêm tải đăng nhập 100 lần/s trong 60 giây. W6 thêm 30 yêu cầu PNG lớn trong 10 giây. Đo p95 của API nền trước, trong và sau, iteration bỏ, kết quả đăng nhập hoặc file hoàn tất. |
| W7 / W7r | W2 nền 400 req/s sau Nginx. W7 giết một API rồi bật lại sau 60 giây. W7r rút và khởi động lại từng API. Đo 5xx, p99 từng giây, thời gian ổn định lại và readiness. |
| WH | 16 VU, 1.000 sơ đồ, 50 vòng mỗi sơ đồ và 9 lần khôi phục, chạy đến khi xong. Đo dung lượng phát sinh của lịch sử với cùng dữ liệu và chuỗi thao tác. |

[Notebook Kaggle trong repo](bench/kaggle/diagramio-bench.ipynb) · [Bộ đo và các workload](bench/README.md) · [Ma trận và tham số](bench/kaggle/run_matrix.sh)

**Chỉ số và công bằng.** p95 là ngưỡng thời gian mà 95% quan sát nằm bên dưới, còn throughput là request hoàn tất trên giây. Sức chứa là bậc tải cao nhất liên tục từ thấp đến cao giữ p95 ≤ 100 ms, lỗi < 1% và đạt ít nhất 95% tốc độ đặt. W2 tăng 100 req/s mỗi bậc 30 giây và loại khoảng chuyển bậc. Số SQL lấy từ `pg_stat_statements`, số khối PostgreSQL lấy từ lượt hit và lượt đọc trong `pg_stat_database`, CPU lấy từ `procstat`. E2E đếm SQL qua datasource proxy với cache tắt. Lượt `final` dùng cùng máy, dataset nguồn, workload và pool tổng cho C0/Cf. Cf thêm Nginx, Redis và các thay đổi B1–B8, vì vậy so sánh tổng cuối đo hiệu quả cả cấu hình. Các phiên riêng có đối chứng gần thay đổi hơn. [ADR-0001](docs/adr/0001-phuong-phap-do.md) · [Mã tính chỉ số và kiểm tra hợp lệ](bench/analysis/report.py)

Hai lượt lặp chỉ cho thấy biến thiên quan sát. Máy ảo có thể khác tốc độ giữa hai phiên dù cùng lớp CPU. Khi máy tạo tải sát trần hoặc hụt iteration, số đo phản ánh cả giới hạn client. Kết quả Locust pha 1 lấy ở commit khác, chủ yếu ghi và dùng cách tạo tải khác, nên chỉ dùng làm tư liệu lịch sử. Số liệu báo cáo dùng C0 chạy lại bằng k6 trong từng đối chứng. [Locust pha 1](docs/pha-1/kiem-thu-tai-locust.md) · [Giới hạn lượt cuối](docs/pha-2/ket-qua.md#136-giới-hạn-của-lượt-cuối)

## 7. Tổng hợp kết quả

### So sánh trực tiếp pha 1 đo lại với pha 2

![W2, p95 theo tốc độ yêu cầu của C0 và Cf trong hai lần lặp](docs/images/phase2-w2-capacity.svg)

**Cách đọc hình.** Ở bậc 200 req/s, cả hai cấu hình đạt tốc độ đặt trong hai lượt. Cf lần 1 giữ SLO đến 600 req/s. Ở lần 2, Cf khựng tại bậc 300 req/s với p95 381 ms và chỉ đạt 274,5 req/s, rồi đạt lại ở 400 và 500. Theo quy tắc liên tục, sức chứa của lượt đó vẫn là 200. Phiên có lỗi lệnh Redis nhưng thiếu chuỗi `prom.csv` để gắn thời điểm lỗi với cú khựng. [CSV lượt cuối](bench/results/20261213-135759-final/summary.csv) · [Các bậc tải và giải thích](docs/pha-2/ket-qua.md#131-so-sánh-c0--c-final)

| Kịch bản Kaggle `final` | Chỉ số | Pha 1 đo lại (C0) | Pha 2 (Cf) | Mức thay đổi và nghĩa |
|---|---|---:|---:|---|
| W2 tăng bậc | Sức chứa hai lần lặp | 200 / 200 req/s | **600 / 200 req/s** | Lần 1 gấp 3, lần 2 ngang C0, trung vị gấp 2 |
| W2 tải đặt 400 req/s | Throughput đạt | 264 req/s | **400 req/s** | +52%, C0 quá tải. p95 5.644 → 25,4 ms phản ánh phần lớn việc thoát xếp hàng ở tải này |
| W2 tải đặt 400 req/s | SQL / khối PostgreSQL mỗi request | 2,14 / 864 | **0,64 / 113** | −70% / −87%, tính cả thay đổi truy vấn và cache |
| W3 20 req/s | p95 mọi thao tác / lưu phiên bản | 171,5 / 161,7 ms | **117,9 / 50,9 ms** | −31% / −69%. PUT khoảng 1 MB vẫn có p95 177,5 ms ở Cf |
| W1 50 VU | Throughput / p95 | 909 req/s / 127,7 ms | 929 req/s / 119,5 ms | +2% / −6%. Cache hai tầng và proxy dùng một phần CPU mà B1 tiết kiệm ở DB |

[Báo cáo lượt cuối](bench/results/20261213-135759-final/report.md) · [Đối chiếu CPU, SQL, cache và W1](docs/pha-2/ket-qua.md#131-so-sánh-c0--c-final)

### Đối chiếu các mục tiêu chất lượng

| Mục tiêu | Bằng chứng và phạm vi | Kết quả |
|---|---|---|
| QA-P1/P2/P3 · Sức chứa W2, SQL W3 và danh sách | Trung vị hai lượt Cf gấp 2 C0, từng lượt biến động. SQL W3 2,17 → 0,65 mỗi request, p95 171,5 → 117,9 ms. p95 danh sách cá nhân/công khai/tìm tên của Cf là 17,7/26,5/38,7 ms, projection bỏ `data`. | **Đạt theo thống kê của bộ đo** |
| QA-A1 · Lỗi một API | W7 lượt cuối, tỷ lệ 5xx dưới 0,01%, ổn định lại 1–4 giây. W7r đạt 0 lỗi 5xx trong cửa sổ đo, p99 cao khi thiếu CPU và chưa quan sát đủ thời gian hồi phục. | **Đạt cho W7** |
| QA-S1 · Mở rộng số API | Thêm JVM trên cùng 3 vCPU chủ yếu tăng dự phòng. Phiên `b4` còn chia nhỏ heap, là một thành phần của chi phí quan sát. | **Chưa đạt trên cấu hình một máy** |
| QA-C1 · 20 người sửa | Lượt cuối ở ba API, 0% 409, p95 lan truyền 47 ms, 0 hụt và 0 đảo thứ tự. 50 người có p95 232 ms. | **Đạt ở 20 người** |
| QA-R1 · Bảo vệ đường đăng nhập | Đúng 5 lần sai được kiểm tra mỗi tài khoản trong W5. p95 của đường còn lại tăng xấp xỉ gấp đôi, mục tiêu ≤ 20%. | **Đạt một phần** |
| QA-P4 · Cô lập export | Hai lượt W6 bất đồng bộ đều 30/30 file. P95 trong đợt tăng 64% với worker chia CPU. Bản SCHED_IDLE chưa đạt ổn định mức ≤ 20%. | **Đạt một phần** |
| QA-ST1 · Giảm ≥ 50% dung lượng WH | C7 giảm 15% với pglz. Kết quả W1–W3 dùng workload khác. | **Chưa đạt** |
| QA-SEC1 / QA-M1 · Thu hồi link và ranh giới domain | Test hai instance kiểm request đầu tiên và phiên STOMP sau thu hồi. ArchUnit kiểm phụ thuộc tầng, framework và các port. | **Có kiểm chứng tự động** |

[Bảng mục tiêu gốc và bằng chứng](docs/pha-2/ket-qua.md#5-đánh-giá-theo-thuộc-tính-chất-lượng)

## 8. Kết luận và giới hạn

Đóng góp lớn nhất là **giảm công việc trên đường truy cập dữ liệu mà vẫn giữ quy tắc quyền và version**. B1 có đối chứng rõ giữa số SQL, lượng dữ liệu, CPU PostgreSQL và sức chứa. B2–B3 bổ sung khả năng phục vụ đường đọc lặp lại, đồng thời phải xử lý nguyên nhân của 409 sai và nguy cơ giữ quyền cũ. B4 thêm dự phòng đã đo được khi mất một API. B8 giúp hai chỉnh sửa độc lập đi qua đường ghi nhỏ hơn và cho client cơ chế bắt kịp từ lịch sử đã commit.

Chi phí chuyển từ SQL và lưu lượng JSON sang bộ nhớ cache, thông báo, tài nguyên JVM, hàng đợi và kỷ luật vận hành. Khi tải thiên ghi, cải thiện throughput tổng cuối chỉ khoảng 2%. Với tải tranh một dòng, mở thêm JVM không gỡ trần khóa. Với tải export hoặc đăng nhập, tách tiến trình hay giới hạn song song làm giảm phạm vi ảnh hưởng, còn ngân sách CPU chung quyết định độ trễ cuối cùng. Dung lượng lịch sử giảm theo tỷ lệ trùng thực tế, nên WH chỉ giảm 15%.

Các phép đo đáng bổ sung khi cần trả lời câu hỏi vận hành gồm W7r ở 300 req/s với cửa sổ 600 giây, W6 với cpuset worker riêng, và W5 với trần CPU tùy chọn. Đo thêm nhiều lần W2 để kiểm xem cú khựng ở lượt cuối có lặp lại, đồng thời lưu chuỗi metric Redis/JIT. Khi đánh giá mở rộng trên nhiều máy, giữ cố định workload và pool tổng, báo riêng phần tài nguyên cấp thêm. Nếu nhóm cần đạt mục tiêu dung lượng WH, thử delta kèm snapshot định kỳ và đo đồng thời chi phí đọc/khôi phục. [Các giới hạn và ma trận tùy chọn](docs/pha-2/ket-qua.md#14-giới-hạn) · [Việc tiếp theo](docs/viec-tiep-theo.md)

## Phụ lục. Demo và phản biện

### Thứ tự trình bày và demo

1. **B1, sau đó B2–B3.** Mở bảng SQL ở §4.1, hình W2 ở §7 và giải thích vì sao số toàn pha 2 khác số B1 riêng. Dùng test hai instance để minh họa một link vừa bị thu hồi không còn dùng được ở bản sao còn lại.
2. **B4.** Trình chiếu [timeline W7](bench/results/20261213-135759-final/charts/incident_Cf3h_w7_fixed400_r1.png) và [timeline W7r](bench/results/20261213-135759-final/charts/incident_Cf3h_w7r_fixed400_r1.png). Giải thích điểm phát hiện lỗi, điều kiện thử lại và thời gian warm-up.
3. **B8.** Mở biểu đồ W4, đối chiếu hai chỉnh sửa trên node khác nhau. Demo test thứ tự hai API, rồi chỉ vào đường bắt kịp bằng log khi hụt sự kiện.
4. **B5–B7.** Nếu còn thời gian, dùng bảng W5 và biểu đồ W6 để minh họa cô lập tải nặng, rồi trình bày vì sao dedup thực tế giảm 15% ở WH và bản sửa V8 cải thiện đường snapshot.

### Lệnh và kết quả dự kiến

Các lệnh Maven dưới đây dùng shell kiểu Bash, Java 21 và Docker đang chạy để Testcontainers dựng PostgreSQL, Redis hoặc Nginx. Trên PowerShell, dùng `./mvnw.cmd` và đặt toàn bộ đối số chứa dấu phẩy sau `-Dtest=` trong dấu nháy. Số hiệu năng để trình chiếu lấy từ kết quả Kaggle lưu sẵn. Test cục bộ minh họa hợp đồng và invariant. [Quy trình kiểm thử](README.md) · [CI](.github/workflows/ci.yml)

```bash
./mvnw -q -Dtest=SqlPerRequestE2eTest,TwoInstanceCacheE2eTest test
./mvnw -q -Dtest=CollaborationOrderingE2eTest,ExportWorkerProcessE2eTest test
```

| Demo | Kết quả dự kiến và điểm mở mã |
|---|---|
| SQL theo endpoint | File sinh ở `target/bench/sql-per-request.md`. Danh sách của chủ dùng 1 SQL, 0 lượt chuyển `data`. Restore dùng 4 SQL, 1 lượt trả `data`. Mở [SqlPerRequestE2eTest](src/test/java/com/diagramio/e2e/SqlPerRequestE2eTest.java). |
| Thu hồi link A → B | Lượt truy cập đầu tiên sau thu hồi bị từ chối, subscriber của link bị đóng. Mở [TwoInstanceCacheE2eTest](src/test/java/com/diagramio/e2e/TwoInstanceCacheE2eTest.java). |
| Thứ tự sự kiện | Hai API sửa đồng thời, proxy test làm chậm Redis ở một đường. Subscriber vẫn nhận các version theo thứ tự trong kịch bản test. Mở [CollaborationOrderingE2eTest](src/test/java/com/diagramio/e2e/CollaborationOrderingE2eTest.java). |
| Job export | API trả 202, worker profile không có web server, job hoàn tất và tải được file. Mở [ExportWorkerProcessE2eTest](src/test/java/com/diagramio/e2e/ExportWorkerProcessE2eTest.java). |

Để chuẩn bị biểu đồ từ file gốc, chạy `python -B bench/analysis/phase2_charts.py`. Muốn lặp phép đo trên Kaggle, chạy notebook với ma trận `final` và `REPS=2` theo [hướng dẫn bộ đo](bench/README.md#1-chạy-trên-kaggle). Khi trình chiếu, mở sẵn các nguồn chính [b12](bench/results/20261126-144513-b12/report.md), [b3](bench/results/20261127-152353-b3/report.md), [b4](bench/results/20261128-050730-b4/report.md), [b8](bench/results/20261213-044756-b8/report.md) và [final](bench/results/20261213-135759-final/report.md).

### Câu hỏi có thể gặp

| Câu hỏi | Hướng trả lời |
|---|---|
| Vì sao nói B1 gấp bốn còn toàn hệ thống chỉ gấp hai theo trung vị? | Hai đối chứng thuộc hai phiên riêng. B1 so C0–C1 trong `b12`. Lượt cuối có Nginx, Redis, mã mới hơn và một lần Cf khựng ở 300 req/s. So sánh trong phiên theo đúng hai lần lặp. |
| Cache có thể trả dữ liệu cũ hoặc cho dùng link đã thu hồi không? | Cache sơ đồ có sàn version và chống nạp ngược sau khi vô hiệu hóa. Các ghi PUT do DB so version. Link chia sẻ dùng dấu đặt trước khi thay đổi, lookup về DB khi không dùng được cache. E2E kiểm request đầu tiên sau thu hồi và phiên WebSocket ở API khác. |
| Vì sao chạy ba bản sao nếu throughput trên Kaggle giảm? | Mục tiêu W7 là tiếp tục phục vụ khi một API chết. Ba JVM dùng chung 3 vCPU và tốn JIT, GC, cache riêng. Kết quả mở rộng khi cấp CPU theo instance cần một phép đo riêng. |
| Nếu hai người sửa cùng một node hoặc bỏ lỡ WS thì sao? | Server áp theo thứ tự commit và quy tắc từng thao tác. Xóa node xóa cạnh liên quan. Client bắt kịp bằng `ops?since=` nếu lịch sử liên tục, hoặc tải lại sơ đồ khi nhận 410. |
| Worker nhận lại có làm sai kết quả khi lượt cũ hoàn tất muộn không? | Worker mới claim với số lần thử mới. Lượt cũ chỉ ghi nếu status vẫn running và số lần thử khớp, nên mất quyền ghi khi job được claim lại. |
| B7 có đạt 50% nếu mỗi phiên bản chỉ sửa 2% không? | WH thực tế giảm 15%. Hash nguyên khối gộp bản trùng, còn bản thay một node tạo khối mới. Delta cần đo cả dung lượng lẫn chi phí dựng lại nội dung. |

**Chuẩn bị trước buổi trình bày.** Chạy trước hai nhóm test trên máy demo, mở sẵn ba biểu đồ và dữ liệu gốc, chốt cách trình bày hai lần lặp W2, lý do W7r chưa đo hết và phạm vi của W4 ở 50 người. Xem các phép đo còn thiếu trong §8 là hướng bổ sung. Các câu hỏi về những lựa chọn này có thể trả lời từ log, ADR và mã triển khai hiện tại.
