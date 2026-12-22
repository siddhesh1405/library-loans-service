package com.siddhesh.library;

import java.net.URI;
import java.util.Map;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.JsonNode;

@RestController
public class LoanController {
    private final LoanService service;
    public LoanController(LoanService service) { this.service = service; }

    @GetMapping("/api/v1/members/{memberId}/loans/current")
    public ResponseEntity<Map<String,Object>> current(@PathVariable long memberId,
            @RequestParam(defaultValue="100") int limit, @RequestParam(defaultValue="0") int offset) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.current(memberId,limit,offset));
    }
    @PostMapping("/api/v1/loans")
    public ResponseEntity<Loan> create(@RequestBody JsonNode body) {
        Loan loan=service.create(body);
        return ResponseEntity.created(URI.create("/api/v1/members/"+loan.memberId()+"/loans/current"))
                .cacheControl(CacheControl.noStore()).body(loan);
    }
    @PostMapping("/api/v1/loans/{loanId}/return")
    public ResponseEntity<Void> returnLoan(@PathVariable long loanId) {
        service.returnLoan(loanId); return ResponseEntity.noContent().build();
    }
    @GetMapping({"/", "/health"})
    public Map<String,String> health() { return Map.of("service","library-loans-service","status","up"); }
}
