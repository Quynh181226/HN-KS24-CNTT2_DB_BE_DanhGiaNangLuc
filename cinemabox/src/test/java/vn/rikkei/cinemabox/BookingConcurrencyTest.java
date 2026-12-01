package vn.rikkei.cinemabox;

import static org.junit.jupiter.api.Assertions.*;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import vn.rikkei.cinemabox.booking.CreateBookingRequest;
import vn.rikkei.cinemabox.movie.MovieRepository;
import vn.rikkei.cinemabox.showtime.RoomRepository;
import vn.rikkei.cinemabox.showtime.Showtime;
import vn.rikkei.cinemabox.showtime.ShowtimeRepository;

/**
 * Kiểm thử đồng thời qua HTTP thật (Tomcat RANDOM_PORT) cho API đặt vé (Mục 4.3.2, 4.3.4c, 4.3.4d).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class BookingConcurrencyTest {

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private ShowtimeRepository showtimeRepository;

    @Autowired
    private MovieRepository movieRepository;

    @Autowired
    private RoomRepository roomRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private Showtime createShowtime(long price, int seats) {
        Showtime s = new Showtime();
        s.setMovie(movieRepository.findById(1L).orElseThrow());
        s.setRoom(roomRepository.findById(1L).orElseThrow());
        s.setStartTime(LocalDateTime.of(2026, 12, 15, 20, 0));
        s.setPrice(price);
        s.setAvailableSeats(seats);
        return showtimeRepository.saveAndFlush(s);
    }

    private ResponseEntity<String> postBooking(Long customerId, Long showtimeId, int quantity) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        HttpEntity<CreateBookingRequest> entity = new HttpEntity<>(
                new CreateBookingRequest(customerId, showtimeId, quantity), headers);
        return restTemplate.postForEntity("/api/bookings", entity, String.class);
    }

    @Test
    void nhieuLuongCungDatMotSuat_banDungBangSoGheVaKhongTuChoiNham() throws Exception {
        int initialSeats = 10;
        int totalThreads = 20;
        Showtime showtime = createShowtime(100_000L, initialSeats);

        ExecutorService pool = Executors.newFixedThreadPool(totalThreads);
        CountDownLatch ready = new CountDownLatch(totalThreads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<ResponseEntity<String>>> futures = new ArrayList<>();

        for (int i = 0; i < totalThreads; i++) {
            futures.add(pool.submit((Callable<ResponseEntity<String>>) () -> {
                ready.countDown();
                start.await();
                return postBooking(2L, showtime.getId(), 1);
            }));
        }

        ready.await();
        start.countDown();

        int okCount = 0;
        int notEnoughCount = 0;
        for (Future<ResponseEntity<String>> f : futures) {
            ResponseEntity<String> res = f.get();
            if (res.getStatusCode().value() == 201) {
                okCount++;
            } else if (res.getStatusCode().value() == 409) {
                assertTrue(res.getBody() != null && res.getBody().contains("NOT_ENOUGH_SEATS"));
                notEnoughCount++;
            } else {
                fail("Mã trạng thái không mong đợi: " + res.getStatusCode() + " body=" + res.getBody());
            }
        }
        pool.shutdown();

        assertEquals(initialSeats, okCount);
        assertEquals(totalThreads - initialSeats, notEnoughCount);
        assertShowtimeInvariant(showtime.getId(), initialSeats);
    }

    @Test
    void nhieuLuongCungDatHaiSuat_khongSuatNaoBanVuot() throws Exception {
        Showtime s1 = createShowtime(100_000L, 6);
        Showtime s2 = createShowtime(120_000L, 5);

        int perShowtimeThreads = 12;
        ExecutorService pool = Executors.newFixedThreadPool(perShowtimeThreads * 2);
        CountDownLatch ready = new CountDownLatch(perShowtimeThreads * 2);
        CountDownLatch start = new CountDownLatch(1);

        List<Future<ResponseEntity<String>>> f1 = new ArrayList<>();
        List<Future<ResponseEntity<String>>> f2 = new ArrayList<>();

        for (int i = 0; i < perShowtimeThreads; i++) {
            f1.add(pool.submit(() -> {
                ready.countDown();
                start.await();
                return postBooking(2L, s1.getId(), 1);
            }));
            f2.add(pool.submit(() -> {
                ready.countDown();
                start.await();
                return postBooking(2L, s2.getId(), 1);
            }));
        }

        ready.await();
        start.countDown();

        long s1Ok = 0;
        for (Future<ResponseEntity<String>> f : f1) {
            if (f.get().getStatusCode().value() == 201) {
                s1Ok++;
            }
        }
        long s2Ok = 0;
        for (Future<ResponseEntity<String>> f : f2) {
            if (f.get().getStatusCode().value() == 201) {
                s2Ok++;
            }
        }
        pool.shutdown();

        assertEquals(6, s1Ok);
        assertEquals(5, s2Ok);
        assertShowtimeInvariant(s1.getId(), 6);
        assertShowtimeInvariant(s2.getId(), 5);
    }

    @Test
    void dongThoiLanThanhToanBiTuChoi_maTraVeVaDuLieuVanDung() throws Exception {
        // Giá 400.000đ, còn 10 ghế:
        // - 6 luồng đặt 1 vé (400.000đ <= 1.000.000đ -> luôn đủ ghế và thanh toán thành công: 201)
        // - 4 luồng đặt 3 vé (1.200.000đ > 1.000.000đ -> dù chạy trước hay sau luôn còn >= 4 ghế, bị cổng từ chối: 402)
        int initialSeats = 10;
        Showtime showtime = createShowtime(400_000L, initialSeats);

        int successRequests = 6;
        int failPaymentRequests = 4;
        int totalThreads = successRequests + failPaymentRequests;

        ExecutorService pool = Executors.newFixedThreadPool(totalThreads);
        CountDownLatch ready = new CountDownLatch(totalThreads);
        CountDownLatch start = new CountDownLatch(1);

        List<Future<ResponseEntity<String>>> okFutures = new ArrayList<>();
        List<Future<ResponseEntity<String>>> failFutures = new ArrayList<>();

        for (int i = 0; i < successRequests; i++) {
            okFutures.add(pool.submit(() -> {
                ready.countDown();
                start.await();
                return postBooking(2L, showtime.getId(), 1);
            }));
        }
        for (int i = 0; i < failPaymentRequests; i++) {
            failFutures.add(pool.submit(() -> {
                ready.countDown();
                start.await();
                return postBooking(2L, showtime.getId(), 3);
            }));
        }

        ready.await();
        start.countDown();

        for (Future<ResponseEntity<String>> f : okFutures) {
            ResponseEntity<String> res = f.get();
            assertEquals(201, res.getStatusCode().value(), "Body: " + res.getBody());
        }
        for (Future<ResponseEntity<String>> f : failFutures) {
            ResponseEntity<String> res = f.get();
            assertEquals(402, res.getStatusCode().value(), "Body: " + res.getBody());
            assertTrue(res.getBody() != null && res.getBody().contains("PAYMENT_FAILED"));
        }
        pool.shutdown();

        Showtime after = showtimeRepository.findById(showtime.getId()).orElseThrow();
        assertEquals(4, after.getAvailableSeats());
        assertShowtimeInvariant(showtime.getId(), initialSeats);
    }

    private void assertShowtimeInvariant(Long showtimeId, int initialSeats) {
        Showtime after = showtimeRepository.findById(showtimeId).orElseThrow();
        assertTrue(after.getAvailableSeats() >= 0);

        Integer confirmedQty = jdbcTemplate.queryForObject(
                "SELECT COALESCE(SUM(quantity), 0) FROM bookings WHERE showtime_id = ? AND status = 'CONFIRMED'",
                Integer.class,
                showtimeId);
        Integer missingRefCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM bookings WHERE showtime_id = ? AND status = 'CONFIRMED' AND (payment_ref IS NULL OR payment_ref = '')",
                Integer.class,
                showtimeId);

        assertEquals(initialSeats, after.getAvailableSeats() + (confirmedQty == null ? 0 : confirmedQty));
        assertEquals(0, missingRefCount == null ? 0 : missingRefCount);
    }
}
