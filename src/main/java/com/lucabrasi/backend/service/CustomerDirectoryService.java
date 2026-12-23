package com.lucabrasi.backend.service;

import java.sql.Date;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** One profile per customer email, built from orders, accounts, notes and Message studio emails. */
@Service
public class CustomerDirectoryService {
    public static final int PAGE = 25;
    private final JdbcTemplate jdbc;

    public CustomerDirectoryService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record Customer(String email, String name, String phone, String city, long orders, long paidRupees,
                           Instant lastOrderAt, boolean registered) { }
    public record Note(long id, String note, LocalDate followUpOn, String createdBy, Instant createdAt) { }
    public record Email(String subject, String status, String sentBy, Instant at) { }
    public record OrderLine(long id, String orderCode, Instant createdAt, String paymentStatus, String fulfillmentStatus,
                            String deliveryStatus, long totalRupees) { }
    public record Profile(Customer customer, List<OrderLine> orders, List<Note> notes, List<Email> emails) { }
    public record FollowUp(String email, String name, String note, LocalDate dueOn) { }

    private static final String DIRECTORY = "SELECT lower(o.customer_email) AS email, MAX(o.customer_name) AS name, MAX(o.customer_phone) AS phone, "
            + "MAX(o.city) AS city, COUNT(*) AS orders, COALESCE(SUM(CASE WHEN o.payment_status='PAID' THEN o.total_paise ELSE 0 END),0) AS paid, "
            + "MAX(o.created_at) AS last_at, MAX(CASE WHEN a.id IS NULL THEN 0 ELSE 1 END) AS registered "
            + "FROM customer_orders o LEFT JOIN customer_accounts a ON lower(a.email)=lower(o.customer_email) ";

    private static Customer row(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new Customer(rs.getString("email"), rs.getString("name"), rs.getString("phone"), rs.getString("city"),
                rs.getLong("orders"), rs.getLong("paid") / 100, rs.getTimestamp("last_at").toInstant(), rs.getInt("registered") == 1);
    }

    @Transactional(readOnly = true)
    public List<Customer> search(String query, int page) {
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        String like = "%" + q.replace("%", "").replace("_", "") + "%";
        return jdbc.query(DIRECTORY + "WHERE ? = '' OR lower(o.customer_email) LIKE ? OR lower(o.customer_name) LIKE ? OR o.customer_phone LIKE ? "
                        + "GROUP BY lower(o.customer_email) ORDER BY MAX(o.created_at) DESC LIMIT ? OFFSET ?",
                (rs, n) -> row(rs), q, like, like, like, PAGE + 1, Math.max(0, page) * PAGE);
    }

    @Transactional(readOnly = true)
    public long total() {
        Long n = jdbc.queryForObject("SELECT COUNT(DISTINCT lower(customer_email)) FROM customer_orders", Long.class);
        return n == null ? 0 : n;
    }

    @Transactional(readOnly = true)
    public Profile profile(String email) {
        String e = email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
        var found = jdbc.query(DIRECTORY + "WHERE lower(o.customer_email)=? GROUP BY lower(o.customer_email)", (rs, n) -> row(rs), e);
        if (found.isEmpty()) throw new IllegalArgumentException("No orders found for " + email + ".");
        var orders = jdbc.query("SELECT id,order_code,created_at,payment_status,fulfillment_status,delivery_status,total_paise FROM customer_orders "
                        + "WHERE lower(customer_email)=? ORDER BY created_at DESC LIMIT 50",
                (rs, n) -> new OrderLine(rs.getLong(1), rs.getString(2), rs.getTimestamp(3).toInstant(), rs.getString(4), rs.getString(5),
                        rs.getString(6), rs.getLong(7) / 100), e);
        var notes = jdbc.query("SELECT id,note,follow_up_on,created_by,created_at FROM customer_notes WHERE customer_email=? ORDER BY created_at DESC LIMIT 50",
                (rs, n) -> new Note(rs.getLong(1), rs.getString(2), rs.getDate(3) == null ? null : rs.getDate(3).toLocalDate(),
                        rs.getString(4), rs.getTimestamp(5).toInstant()), e);
        var emails = jdbc.query("SELECT subject,status,sent_by,created_at FROM message_log WHERE lower(recipient)=? ORDER BY created_at DESC LIMIT 20",
                (rs, n) -> new Email(rs.getString(1), rs.getString(2), rs.getString(3), rs.getTimestamp(4).toInstant()), e);
        return new Profile(found.get(0), orders, notes, emails);
    }

    @Transactional
    public void addNote(String email, String note, LocalDate followUpOn) {
        String e = email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
        String text = note == null ? "" : note.strip();
        if (text.isEmpty() || text.length() > 1000) throw new IllegalArgumentException("Write a note of up to 1,000 characters.");
        if (followUpOn != null && followUpOn.isBefore(LocalDate.now(OrderService.INDIA))) throw new IllegalArgumentException("Pick a follow-up date from today onwards.");
        profile(e);
        String actor = SecurityContextHolder.getContext().getAuthentication() == null ? "system"
                : SecurityContextHolder.getContext().getAuthentication().getName();
        jdbc.update("INSERT INTO customer_notes(customer_email,note,follow_up_on,created_by) VALUES(?,?,?,?)",
                e, text, followUpOn == null ? null : Date.valueOf(followUpOn), actor);
    }

    @Transactional(readOnly = true)
    public List<FollowUp> followUpsDue() {
        return jdbc.query("SELECT n.customer_email, (SELECT MAX(customer_name) FROM customer_orders o WHERE lower(o.customer_email)=n.customer_email), "
                        + "n.note, n.follow_up_on FROM customer_notes n WHERE n.follow_up_on IS NOT NULL AND n.follow_up_on <= ? ORDER BY n.follow_up_on LIMIT 20",
                (rs, n) -> new FollowUp(rs.getString(1), rs.getString(2), rs.getString(3), rs.getDate(4).toLocalDate()),
                Date.valueOf(LocalDate.now(OrderService.INDIA)));
    }
}
