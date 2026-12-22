package com.siddhesh.library;

import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

@Repository
public class LoanRepository {
    public static final String CURRENT_QUERY = """
        SELECT l.id, l.member_id, l.copy_id, b.title, l.borrowed_at, l.due_at
        FROM loans l
        JOIN copies c ON c.id = l.copy_id
        JOIN books b ON b.id = c.book_id
        WHERE l.member_id = ? AND l.returned_at IS NULL
        ORDER BY l.borrowed_at DESC, l.id DESC
        LIMIT ? OFFSET ?
        """;
    private static final RowMapper<Loan> MAPPER = (rs, row) -> new Loan(
        rs.getLong("id"), rs.getLong("member_id"), rs.getLong("copy_id"), rs.getString("title"),
        rs.getObject("borrowed_at", java.time.OffsetDateTime.class),
        rs.getObject("due_at", java.time.OffsetDateTime.class));
    private final JdbcTemplate jdbc;
    public LoanRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }
    public boolean memberExists(long id) {
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM members WHERE id=?)", Boolean.class, id));
    }
    public boolean copyExists(long id) {
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM copies WHERE id=?)", Boolean.class, id));
    }
    public List<Loan> current(long memberId, int limit, int offset) {
        return jdbc.query(CURRENT_QUERY, MAPPER, memberId, limit, offset);
    }
    public long create(long memberId, long copyId) {
        return jdbc.queryForObject("""
            INSERT INTO loans(member_id, copy_id, due_at)
            VALUES (?, ?, CURRENT_TIMESTAMP + INTERVAL '14 days') RETURNING id
            """, Long.class, memberId, copyId);
    }
    public Loan find(long id) {
        var rows = jdbc.query("""
            SELECT l.id, l.member_id, l.copy_id, b.title, l.borrowed_at, l.due_at
            FROM loans l JOIN copies c ON c.id=l.copy_id JOIN books b ON b.id=c.book_id WHERE l.id=?
            """, MAPPER, id);
        if (rows.isEmpty()) throw new ApiException(404, "not_found", java.util.Map.of("loanId", "does not exist"));
        return rows.get(0);
    }
    public boolean returnLoan(long id) {
        // Repeated returns preserve the first return timestamp.
        return jdbc.update("UPDATE loans SET returned_at=COALESCE(returned_at,CURRENT_TIMESTAMP) WHERE id=?", id) == 1;
    }
}
