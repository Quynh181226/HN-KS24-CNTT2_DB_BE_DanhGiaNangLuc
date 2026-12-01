package vn.rikkei.cinemabox;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import vn.rikkei.cinemabox.booking.Booking;
import vn.rikkei.cinemabox.booking.BookingRepository;
import vn.rikkei.cinemabox.movie.MovieRepository;
import vn.rikkei.cinemabox.showtime.RoomRepository;
import vn.rikkei.cinemabox.showtime.Showtime;
import vn.rikkei.cinemabox.showtime.ShowtimeRepository;

/**
 * Kiểm thử các tình huống khó của API đặt vé và huỷ vé (Mục 4.3.1, 4.3.3, 4.3.4).
 */
@SpringBootTest
@AutoConfigureMockMvc
class BookingApiTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private ShowtimeRepository showtimeRepository;

    @Autowired
    private BookingRepository bookingRepository;

    @Autowired
    private MovieRepository movieRepository;

    @Autowired
    private RoomRepository roomRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private Showtime createTestShowtime(long price, int availableSeats) {
        Showtime s = new Showtime();
        s.setMovie(movieRepository.findById(1L).orElseThrow());
        s.setRoom(roomRepository.findById(1L).orElseThrow());
        s.setStartTime(LocalDateTime.of(2026, 12, 10, 19, 0));
        s.setPrice(price);
        s.setAvailableSeats(availableSeats);
        return showtimeRepository.saveAndFlush(s);
    }

    @Test
    void datVeThanhCong_standardVaGoldGiam20PhanTramLamTronXuong() throws Exception {
        // Giá lẻ 100.001đ để kiểm tra làm tròn xuống khi giảm 20%: 100.001 * 0.8 = 80.000,8 -> 80.000
        Showtime showtime = createTestShowtime(100_001L, 10);

        // Customer 1 là GOLD
        String goldBody = """
                { "customerId": 1, "showtimeId": %d, "quantity": 1 }
                """.formatted(showtime.getId());
        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(goldBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.totalAmount").value(80_000L))
                .andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.paymentRef").isNotEmpty());

        // Customer 2 là STANDARD, đặt vừa đúng số ghế còn lại (9 ghế -> không đủ, 6 ghế -> đủ)
        String stdBody = """
                { "customerId": 2, "showtimeId": %d, "quantity": 6 }
                """.formatted(showtime.getId());
        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(stdBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.totalAmount").value(600_006L))
                .andExpect(jsonPath("$.status").value("CONFIRMED"));

        Showtime updated = showtimeRepository.findById(showtime.getId()).orElseThrow();
        assertEquals(3, updated.getAvailableSeats());

        // Đặt 4 ghế khi chỉ còn 3 -> 409 NOT_ENOUGH_SEATS, không đổi dữ liệu
        String overBody = """
                { "customerId": 2, "showtimeId": %d, "quantity": 4 }
                """.formatted(showtime.getId());
        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(overBody))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("NOT_ENOUGH_SEATS"));

        assertEquals(3, showtimeRepository.findById(showtime.getId()).orElseThrow().getAvailableSeats());
    }

    @Test
    void datVeSaiDuLieuVaKhongTonTai_khongLamDoiDuLieu() throws Exception {
        Showtime showtime = createTestShowtime(100_000L, 5);

        // quantity = 0 hoặc 7 -> 400 VALIDATION_FAILED
        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "customerId": 2, "showtimeId": %d, "quantity": 7 }
                                """.formatted(showtime.getId())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.details[0].field").value("quantity"));

        // customerId không tồn tại -> 404 NOT_FOUND
        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "customerId": 99999, "showtimeId": %d, "quantity": 2 }
                                """.formatted(showtime.getId())))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("NOT_FOUND"));

        // showtimeId không tồn tại -> 404 NOT_FOUND
        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "customerId": 2, "showtimeId": 99999, "quantity": 2 }
                                """))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("NOT_FOUND"));

        assertEquals(5, showtimeRepository.findById(showtime.getId()).orElseThrow().getAvailableSeats());
    }

    @Test
    void thanhToanBiTuChoi_tra402VaHoanTacDuLieu() throws Exception {
        Showtime showtime = createTestShowtime(250_000L, 12);
        long bookingsBefore = bookingRepository.count();

        // 5 * 250.000 = 1.250.000 > 1.000.000 -> FakePaymentGateway ném PaymentFailedException
        String body = """
                { "customerId": 2, "showtimeId": %d, "quantity": 5 }
                """.formatted(showtime.getId());

        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isPaymentRequired())
                .andExpect(jsonPath("$.status").value(402))
                .andExpect(jsonPath("$.error").value("PAYMENT_FAILED"));

        // Số ghế phải giữ nguyên 12 và không có vé CONFIRMED nào được tạo thêm
        Showtime after = showtimeRepository.findById(showtime.getId()).orElseThrow();
        assertEquals(12, after.getAvailableSeats());
        assertEquals(bookingsBefore, bookingRepository.count());
    }

    @Test
    void huyVeConfirmed_traLaiGheVaChanHuyLanHai() throws Exception {
        Showtime showtime = createTestShowtime(100_000L, 10);

        MvcResult created = mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "customerId": 2, "showtimeId": %d, "quantity": 4 }
                                """.formatted(showtime.getId())))
                .andExpect(status().isCreated())
                .andReturn();

        JsonNode json = objectMapper.readTree(created.getResponse().getContentAsString());
        long bookingId = json.get("id").asLong();
        assertEquals(6, showtimeRepository.findById(showtime.getId()).orElseThrow().getAvailableSeats());

        // Huỷ lần 1 -> 200, status CANCELLED, ghế trả lại thành 10
        mvc.perform(post("/api/bookings/" + bookingId + "/cancel"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(bookingId))
                .andExpect(jsonPath("$.status").value("CANCELLED"));

        Booking cancelled = bookingRepository.findById(bookingId).orElseThrow();
        assertEquals("CANCELLED", cancelled.getStatus());
        assertEquals(10, showtimeRepository.findById(showtime.getId()).orElseThrow().getAvailableSeats());

        // Huỷ lần 2 -> 409 INVALID_STATE, không cộng trùng ghế
        mvc.perform(post("/api/bookings/" + bookingId + "/cancel"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.error").value("INVALID_STATE"));
        assertEquals(10, showtimeRepository.findById(showtime.getId()).orElseThrow().getAvailableSeats());

        // Huỷ vé không tồn tại -> 404 NOT_FOUND
        mvc.perform(post("/api/bookings/99999/cancel"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("NOT_FOUND"));
    }

    @Test
    void coSoDuLieuTuChanSoGheAm() {
        Showtime showtime = createTestShowtime(100_000L, 5);
        assertThrows(DataIntegrityViolationException.class, () ->
                jdbcTemplate.update("UPDATE showtimes SET available_seats = -1 WHERE id = ?", showtime.getId()));
    }
}
