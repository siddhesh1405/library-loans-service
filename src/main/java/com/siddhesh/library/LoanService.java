package com.siddhesh.library;

import java.util.*;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;

@Service
public class LoanService {
    private final LoanRepository repository;
    public LoanService(LoanRepository repository) { this.repository = repository; }

    public Map<String,Object> current(long memberId, int limit, int offset) {
        positive(memberId, "memberId");
        if (limit < 1 || limit > 200) throw ApiException.invalid("limit", "must be between 1 and 200");
        if (offset < 0 || offset > 1000000) throw ApiException.invalid("offset", "must be between 0 and 1000000");
        if (!repository.memberExists(memberId)) throw missing("memberId");
        var rows = repository.current(memberId, limit + 1, offset);
        boolean more = rows.size() > limit;
        Map<String,Object> response = new LinkedHashMap<>();
        response.put("memberId", memberId); response.put("items", rows.subList(0, Math.min(limit, rows.size())));
        response.put("limit", limit); response.put("offset", offset);
        response.put("nextOffset", more ? offset + limit : null);
        return response;
    }

    public Loan create(JsonNode body) {
        if (body == null || !body.isObject()) throw ApiException.invalid("body", "must be a JSON object");
        Map<String,String> errors = new LinkedHashMap<>();
        body.properties().forEach(e -> {
            if (!Set.of("memberId", "copyId").contains(e.getKey())) errors.put(e.getKey(), "is not allowed");
        });
        for (String field : List.of("memberId", "copyId")) {
            JsonNode n = body.get(field);
            if (n == null || n.isNull()) errors.put(field, "is required");
            else if (!n.isIntegralNumber() || !n.canConvertToLong() || n.asLong() < 1)
                errors.put(field, "must be a positive integer");
        }
        if (!errors.isEmpty()) throw new ApiException(400,"validation_failed",errors);
        long memberId=body.get("memberId").asLong(), copyId=body.get("copyId").asLong();
        if (!repository.memberExists(memberId)) throw missing("memberId");
        if (!repository.copyExists(copyId)) throw missing("copyId");
        try {
            // No check-then-insert availability race: the database decides who wins.
            return repository.find(repository.create(memberId, copyId));
        } catch (DuplicateKeyException ex) {
            throw new ApiException(409,"copy_already_on_loan", Map.of("copyId", "must be returned before it can be lent again"));
        }
    }
    public void returnLoan(long id) {
        positive(id,"loanId");
        if (!repository.returnLoan(id)) throw missing("loanId");
    }
    private void positive(long id, String field) {
        if (id < 1) throw ApiException.invalid(field,"must be a positive integer");
    }
    private ApiException missing(String field) {
        return new ApiException(404,"not_found",Map.of(field,"does not exist"));
    }
}
