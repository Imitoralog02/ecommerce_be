package com.neora.shared.admin;

import com.neora.shared.error.ConflictException;
import com.neora.shared.error.NotFoundException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

/** Persists a create result in the same local transaction as its business rows. */
public class CreationRequests {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public CreationRequests(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    public <T> T replay(String scope, String actor, UUID key, Object input, Class<T> type) {
        var rows = jdbc.queryForList("""
                SELECT response::text, submission=?::jsonb AS same
                FROM admin.creation_requests WHERE scope=? AND actor_id=? AND request_key=?
                """, json.writeValueAsString(input), scope, actor, key);
        if (rows.isEmpty()) return null;
        return read(rows.getFirst(), type);
    }

    @SuppressWarnings("unchecked")
    public Map<String,Object> lookup(String scope,String actor,UUID key) {
        var rows=jdbc.queryForList("SELECT response::text FROM admin.creation_requests WHERE scope=? AND actor_id=? AND request_key=? AND response IS NOT NULL",scope,actor,key);
        if(rows.isEmpty())throw new NotFoundException("Chưa có kết quả tạo với mã yêu cầu này.");
        return json.readValue(rows.getFirst().get("response").toString(),Map.class);
    }

    @Transactional
    public <T> T execute(String scope, String actor, UUID key, Object input, Class<T> type,
                         Supplier<T> create) {
        if (key == null) return create.get(); // Earlier clients remain compatible.
        String submission = json.writeValueAsString(input);
        jdbc.update("""
                INSERT INTO admin.creation_requests(scope,actor_id,request_key,submission)
                VALUES (?,?,?,?::jsonb) ON CONFLICT DO NOTHING
                """, scope, actor, key, submission);
        var row = jdbc.queryForMap("""
                SELECT response::text, submission=?::jsonb AS same FROM admin.creation_requests
                WHERE scope=? AND actor_id=? AND request_key=? FOR UPDATE
                """, submission, scope, actor, key);
        T previous = read(row, type);
        if (previous != null) return previous;
        T result = create.get();
        jdbc.update("""
                UPDATE admin.creation_requests SET response=?::jsonb
                WHERE scope=? AND actor_id=? AND request_key=?
                """, json.writeValueAsString(result), scope, actor, key);
        return result;
    }

    private <T> T read(Map<String, Object> row, Class<T> type) {
        if (!Boolean.TRUE.equals(row.get("same"))) {
            throw new ConflictException("Mã gửi lại đã được dùng cho nội dung khác. Vui lòng tạo yêu cầu mới.");
        }
        Object response = row.get("response");
        return response == null ? null : json.readValue(response.toString(), type);
    }
}
