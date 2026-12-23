package com.lucabrasi.backend.service;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Per-PIN pauses. A paused PIN is not serviceable on the storefront and checkout refuses it. */
@Service
public class PinSettingsService {
    private final JdbcTemplate jdbc;
    private final ActivityService activity;

    public PinSettingsService(JdbcTemplate jdbc, ActivityService activity) {
        this.jdbc = jdbc;
        this.activity = activity;
    }

    public record PinRow(String pincode, String city, long orders, List<String> hubs, List<String> riders,
                         boolean paused, String note) {
        public String status() {
            return paused ? "Paused" : !riders.isEmpty() ? "Local delivery" : !hubs.isEmpty() ? "Partner hub" : "Courier only";
        }
    }

    @Transactional(readOnly = true)
    public Optional<String> pausedNote(String pincode) {
        if (pincode == null) return Optional.empty();
        var rows = jdbc.query("SELECT COALESCE(note,'') FROM pin_settings WHERE pincode=? AND paused=TRUE", (rs, n) -> rs.getString(1), pincode.trim());
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    @Transactional
    public void setPaused(String pincode, boolean paused, String note) {
        String pin = pincode == null ? "" : pincode.trim();
        if (!pin.matches("[1-9][0-9]{5}")) throw new IllegalArgumentException("Enter a valid 6-digit PIN code.");
        String cleanNote = note == null || note.isBlank() ? null : note.strip().substring(0, Math.min(300, note.strip().length()));
        var auth = SecurityContextHolder.getContext().getAuthentication();
        String actor = auth == null ? "system" : auth.getName();
        int updated = jdbc.update("UPDATE pin_settings SET paused=?, note=?, updated_by=?, updated_at=? WHERE pincode=?",
                paused, cleanNote, actor, Timestamp.from(Instant.now()), pin);
        if (updated == 0) {
            jdbc.update("INSERT INTO pin_settings(pincode,paused,note,updated_by) VALUES(?,?,?,?)", pin, paused, cleanNote, actor);
        }
        activity.record("PIN", pin, paused ? "Deliveries paused" : "Deliveries resumed", cleanNote);
    }

    /** PINs seen on orders, written as exact rules, or paused; with who can serve each. */
    @Transactional(readOnly = true)
    public List<PinRow> directory(PartnerOperationsService partners) {
        var pins = new java.util.TreeMap<String, Object[]>();
        jdbc.query("SELECT pincode, MAX(city), COUNT(*) FROM customer_orders GROUP BY pincode", rs -> {
            pins.put(rs.getString(1), new Object[]{rs.getString(2), rs.getLong(3)});
        });
        for (String rules : jdbc.queryForList("SELECT serviceable_pincodes FROM delivery_partners WHERE active=TRUE "
                + "UNION ALL SELECT serviceable_pincodes FROM brand_partners WHERE status='APPROVED'", String.class)) {
            if (rules != null) for (String r : rules.split("[,\\s]+")) if (r.matches("[0-9]{6}")) pins.putIfAbsent(r, new Object[]{null, 0L});
        }
        var settings = new java.util.HashMap<String, Object[]>();
        jdbc.query("SELECT pincode, paused, note FROM pin_settings", rs -> {
            settings.put(rs.getString(1), new Object[]{rs.getBoolean(2), rs.getString(3)});
            pins.putIfAbsent(rs.getString(1), new Object[]{null, 0L});
        });
        return pins.entrySet().stream().limit(300).map(e -> {
            var s = settings.get(e.getKey());
            return new PinRow(e.getKey(), (String) e.getValue()[0], (Long) e.getValue()[1],
                    partners.eligibleBrandPartners(e.getKey()).stream().map(b -> b.getBusinessName()).toList(),
                    partners.eligibleDeliveryPartners(e.getKey()).stream().map(r -> r.getFullName()).toList(),
                    s != null && (Boolean) s[0], s == null ? null : (String) s[1]);
        }).toList();
    }
}
