package vn.rikkei.cinemabox;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.support.EncodedResource;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ScriptUtils;

/**
 * Kiểm chứng các tệp SQL trong thư mục sql/ trên H2 chế độ MySQL với dữ liệu chuẩn.
 */
class SqlVerificationTest {

    private JdbcTemplate jdbc;

    @BeforeEach
    void setUp() throws Exception {
        DriverManagerDataSource ds = new DriverManagerDataSource(
                "jdbc:h2:mem:sqlverify;DB_CLOSE_DELAY=-1;MODE=MySQL", "sa", "");
        jdbc = new JdbcTemplate(ds);
        try (Connection conn = ds.getConnection()) {
            ScriptUtils.executeSqlScript(conn,
                    new EncodedResource(new FileSystemResource("src/main/resources/schema.sql"), StandardCharsets.UTF_8));
            ScriptUtils.executeSqlScript(conn,
                    new EncodedResource(new FileSystemResource("src/main/resources/data.sql"), StandardCharsets.UTF_8));
        }
        jdbc.execute("DROP TABLE IF EXISTS employees");
    }

    private String readQuery(String relativePath) throws Exception {
        String raw = Files.readString(Path.of(relativePath), StandardCharsets.UTF_8);
        return raw.replaceFirst("(?m)^--.*$", "").trim().replaceAll(";\\s*$", "");
    }

    @Test
    void i1_phimThang11_dungCotVaSapXep() throws Exception {
        List<Map<String, Object>> rows = jdbc.queryForList(readQuery("sql/intern/i1_phim_thang_11.sql"));
        assertEquals(3, rows.size());
        assertEquals(List.of("TITLE", "GENRE", "RELEASE_DATE"),
                rows.get(0).keySet().stream().map(String::toUpperCase).toList());
        assertEquals("Chú Mèo Phi Hành Gia", rows.get(0).get("TITLE"));
        assertEquals("Biệt Đội Sấm Sét", rows.get(1).get("TITLE"));
        assertEquals("Ngôi Nhà Trong Sương", rows.get(2).get("TITLE"));
    }

    @Test
    void i2_suatBuoiToi_dungCotVaSapXep() throws Exception {
        List<Map<String, Object>> rows = jdbc.queryForList(readQuery("sql/intern/i2_suat_buoi_toi.sql"));
        assertFalse(rows.isEmpty());
        assertEquals(List.of("TITLE", "ROOM_NAME", "START_TIME", "AVAILABLE_SEATS"),
                rows.get(0).keySet().stream().map(String::toUpperCase).toList());
        for (Map<String, Object> row : rows) {
            int seats = ((Number) row.get("AVAILABLE_SEATS")).intValue();
            assertTrue(seats >= 1);
        }
    }

    @Test
    void i3_veKhachGold_dungCotVaSapXep() throws Exception {
        List<Map<String, Object>> rows = jdbc.queryForList(readQuery("sql/intern/i3_ve_khach_gold.sql"));
        assertEquals(6, rows.size());
        assertEquals(List.of("BOOKING_ID", "FULL_NAME", "TITLE", "TOTAL_AMOUNT"),
                rows.get(0).keySet().stream().map(String::toUpperCase).toList());
        long prev = Long.MAX_VALUE;
        for (Map<String, Object> row : rows) {
            long amount = ((Number) row.get("TOTAL_AMOUNT")).longValue();
            assertTrue(amount <= prev);
            prev = amount;
        }
    }

    @Test
    void f1_employees_kiemTraRangBuoc() throws Exception {
        String ddl = Files.readString(Path.of("sql/fresher/f1_employees.sql"), StandardCharsets.UTF_8);
        jdbc.execute(ddl);

        // Chèn hợp lệ (bỏ qua room_id và hired_at)
        jdbc.update("INSERT INTO employees (full_name, email, role, salary) VALUES (?, ?, ?, ?)",
                "Nguyễn Văn A", "a.nv@cinema.vn", "CASHIER", 4000000L);
        Map<String, Object> emp = jdbc.queryForMap("SELECT * FROM employees WHERE email = 'a.nv@cinema.vn'");
        assertNotNull(emp.get("ID"));
        assertNull(emp.get("ROOM_ID"));
        assertNotNull(emp.get("HIRED_AT"));

        // Chèn hợp lệ với room_id tồn tại
        jdbc.update("INSERT INTO employees (full_name, email, role, room_id, salary) VALUES (?, ?, ?, ?, ?)",
                "Trần Thị B", "b.tt@cinema.vn", "MANAGER", 1L, 12000000L);

        // Trùng email -> bị chặn
        assertThrows(DataAccessException.class, () ->
                jdbc.update("INSERT INTO employees (full_name, email, role, salary) VALUES (?, ?, ?, ?)",
                        "Khác", "a.nv@cinema.vn", "TECHNICIAN", 5000000L));

        // room_id không tồn tại -> bị chặn
        assertThrows(DataAccessException.class, () ->
                jdbc.update("INSERT INTO employees (full_name, email, role, room_id, salary) VALUES (?, ?, ?, ?, ?)",
                        "Sai Phòng", "saiphong@cinema.vn", "CASHIER", 9999L, 5000000L));

        // role không hợp lệ -> bị chặn
        assertThrows(DataAccessException.class, () ->
                jdbc.update("INSERT INTO employees (full_name, email, role, salary) VALUES (?, ?, ?, ?)",
                        "Sai Role", "sairole@cinema.vn", "ADMIN", 5000000L));

        // salary < 4.000.000 -> bị chặn
        assertThrows(DataAccessException.class, () ->
                jdbc.update("INSERT INTO employees (full_name, email, role, salary) VALUES (?, ?, ?, ?)",
                        "Lương Thấp", "luongthap@cinema.vn", "CASHIER", 3999999L));

        // Cột bắt buộc NULL -> bị chặn
        assertThrows(DataAccessException.class, () ->
                jdbc.update("INSERT INTO employees (full_name, email, role, salary) VALUES (?, ?, ?, ?)",
                        null, "noname@cinema.vn", "CASHIER", 5000000L));
    }

    @Test
    void f2_veTheoTheLoai_dungSoLieu() throws Exception {
        List<Map<String, Object>> rows = jdbc.queryForList(readQuery("sql/fresher/f2_ve_theo_the_loai.sql"));
        assertEquals(5, rows.size());
        assertEquals(List.of("GENRE", "SO_PHIM", "SO_VE"),
                rows.get(0).keySet().stream().map(String::toUpperCase).toList());
        for (Map<String, Object> row : rows) {
            assertNotNull(row.get("SO_VE"));
        }
    }

    @Test
    void f3_khachMuaNhieu_dungSoLieu() throws Exception {
        List<Map<String, Object>> rows = jdbc.queryForList(readQuery("sql/fresher/f3_khach_mua_nhieu.sql"));
        assertFalse(rows.isEmpty());
        assertEquals(List.of("FULL_NAME", "EMAIL", "TONG_VE"),
                rows.get(0).keySet().stream().map(String::toUpperCase).toList());
        for (Map<String, Object> row : rows) {
            long total = ((Number) row.get("TONG_VE")).longValue();
            assertTrue(total >= 6);
        }
    }
}
