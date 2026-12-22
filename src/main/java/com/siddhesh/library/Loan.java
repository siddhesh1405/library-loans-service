package com.siddhesh.library;

import java.time.OffsetDateTime;

public record Loan(long id, long memberId, long copyId, String title,
                   OffsetDateTime borrowedAt, OffsetDateTime dueAt) {}
