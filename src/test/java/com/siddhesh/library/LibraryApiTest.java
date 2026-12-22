package com.siddhesh.library;

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import java.net.URI;
import java.net.http.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.*;
import tools.jackson.databind.*;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("demo")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class LibraryApiTest {
    static final EmbeddedPostgres database;
    static {
        try { database=EmbeddedPostgres.builder().setPort(0).start(); }
        catch (Exception ex) { throw new ExceptionInInitializerError(ex); }
    }
    @DynamicPropertySource static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url",()->database.getJdbcUrl("postgres","postgres"));
        registry.add("spring.datasource.username",()->"postgres");
        registry.add("spring.datasource.password",()->"");
    }
    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;
    final ObjectMapper json=new ObjectMapper();
    final HttpClient client=HttpClient.newHttpClient();
    HttpResponse<String> request(String path,String method,String body) throws Exception {
        var builder=HttpRequest.newBuilder(URI.create("http://localhost:"+port+path))
                .header("Content-Type","application/json");
        builder.method(method,body==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofString(body));
        return client.send(builder.build(),HttpResponse.BodyHandlers.ofString());
    }
    HttpResponse<String> get(String path) throws Exception { return request(path,"GET",null); }
    HttpResponse<String> create(long member,long copy) throws Exception {
        return request("/api/v1/loans","POST","{\"memberId\":"+member+",\"copyId\":"+copy+"}");
    }
    @Test @Order(1) void seededRelationsAndCurrentOrder() throws Exception {
        assertEquals(12000,jdbc.queryForObject("SELECT count(*) FROM loans",Long.class));
        assertEquals(1000,jdbc.queryForObject("SELECT count(*) FROM books",Long.class));
        assertEquals(15000,jdbc.queryForObject("SELECT count(*) FROM copies",Long.class));
        assertEquals(1000,jdbc.queryForObject("SELECT count(*) FROM members",Long.class));
        var response=get("/api/v1/members/42/loans/current");assertEquals(200,response.statusCode());
        var items=json.readTree(response.body()).get("items");assertEquals(2,items.size());
        assertEquals(11042,items.get(0).get("id").asLong());
        assertEquals(10042,items.get(1).get("id").asLong());
        for (var item:items) {
            assertEquals("Book 42",item.get("title").asString());
            assertNotNull(item.get("dueAt"));
        }
        // An existing member with all loans returned should have an empty result, not 404.
        jdbc.update("INSERT INTO members(id,name) VALUES (1001,'No current loans')");
        var empty=get("/api/v1/members/1001/loans/current");
        assertEquals(200,empty.statusCode());assertEquals(0,json.readTree(empty.body()).get("items").size());
    }
    @Test @Order(2) void paginationAndValidation() throws Exception {
        var first=json.readTree(get("/api/v1/members/42/loans/current?limit=1").body());
        assertEquals(1,first.get("items").size());assertEquals(1,first.get("nextOffset").asInt());
        var second=json.readTree(get("/api/v1/members/42/loans/current?limit=1&offset=1").body());
        assertNotEquals(first.get("items").get(0).get("id"),second.get("items").get(0).get("id"));
        assertTrue(second.get("nextOffset").isNull());
        for (String path:List.of("/api/v1/members/0/loans/current","/api/v1/members/x/loans/current",
                "/api/v1/members/42/loans/current?limit=0","/api/v1/members/42/loans/current?limit=201",
                "/api/v1/members/42/loans/current?offset=-1","/api/v1/members/42/loans/current?limit=hello"))
            assertEquals(400,get(path).statusCode(),path);
        assertEquals(404,get("/api/v1/members/999999/loans/current").statusCode());
        long before=jdbc.queryForObject("SELECT count(*) FROM loans",Long.class);
        for(String body:List.of("{","[]","null","{}","{\"memberId\":\"42\",\"copyId\":13000}",
                "{\"memberId\":42,\"copyId\":1.5}","{\"memberId\":42,\"copyId\":13000,\"role\":\"admin\"}")) {
            var response=request("/api/v1/loans","POST",body);
            assertEquals(400,response.statusCode(),body);assertTrue(response.body().contains("fields"));
        }
        assertEquals(before,jdbc.queryForObject("SELECT count(*) FROM loans",Long.class));
        assertEquals(404,create(999999,13000).statusCode());
        assertEquals(404,create(42,999999).statusCode());
    }
    @Test @Order(3) void concurrentLendingAndReturn() throws Exception {
        ExecutorService pool=Executors.newFixedThreadPool(8);
        long id=0;
        try {
            var calls=new ArrayList<Callable<HttpResponse<String>>>();
            for(int i=0;i<8;i++) { final int member=i+1;calls.add(()->create(member,13000)); }
            int successes=0,conflicts=0;
            for(var future:pool.invokeAll(calls)) {
                var response=future.get();
                if(response.statusCode()==201) {successes++;id=json.readTree(response.body()).get("id").asLong();}
                else if(response.statusCode()==409) conflicts++;
                else fail("Unexpected response: "+response.statusCode()+response.body());
            }
            assertEquals(1,successes);assertEquals(7,conflicts);
        } finally {pool.shutdownNow();}
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM loans WHERE copy_id=13000 AND returned_at IS NULL",Long.class));
        assertEquals(204,request("/api/v1/loans/"+id+"/return","POST",null).statusCode());
        String timestamp=jdbc.queryForObject("SELECT returned_at::text FROM loans WHERE id=?",String.class,id);
        assertEquals(204,request("/api/v1/loans/"+id+"/return","POST",null).statusCode());
        assertEquals(timestamp,jdbc.queryForObject("SELECT returned_at::text FROM loans WHERE id=?",String.class,id));
        assertEquals(201,create(8,13000).statusCode());
        assertEquals(404,request("/api/v1/loans/999999/return","POST",null).statusCode());
    }
    @Test @Order(4) void databasePreventsBypassingApi() throws Exception {
        try(var connection=database.getPostgresDatabase().getConnection();var statement=connection.createStatement()) {
            var duplicate=assertThrows(java.sql.SQLException.class,()->statement.executeUpdate(
                "INSERT INTO loans(member_id,copy_id,due_at) VALUES (1,10042,CURRENT_TIMESTAMP+INTERVAL '14 days')"));
            assertEquals("23505",duplicate.getSQLState());
            var foreignKey=assertThrows(java.sql.SQLException.class,()->statement.executeUpdate(
                "INSERT INTO copies(book_id,barcode) VALUES (999999,'invalid-book')"));
            assertEquals("23503",foreignKey.getSQLState());
        }
    }
    @Test @Order(5) void deterministicTieBreaker() throws Exception {
        jdbc.update("INSERT INTO members(id,name) VALUES(1002,'Ordering test')");
        jdbc.update("INSERT INTO loans(member_id,copy_id,borrowed_at,due_at) VALUES (1002,14000,'2026-02-01Z','2026-02-15Z'),(1002,14001,'2026-02-01Z','2026-02-15Z')");
        var items=json.readTree(get("/api/v1/members/1002/loans/current").body()).get("items");
        assertEquals(2,items.size());assertTrue(items.get(0).get("id").asLong()>items.get(1).get("id").asLong());
    }
    @Test @Order(6) void demoSeedPreservesExistingLoans() {
        long before=jdbc.queryForObject("SELECT count(*) FROM loans",Long.class);
        var timestamps=jdbc.queryForList("SELECT returned_at FROM loans WHERE copy_id=13000 ORDER BY id");
        var seed=new org.springframework.jdbc.datasource.init.ResourceDatabasePopulator(
                new org.springframework.core.io.ClassPathResource("seed.sql"));
        seed.execute(java.util.Objects.requireNonNull(jdbc.getDataSource()));
        assertEquals(before,jdbc.queryForObject("SELECT count(*) FROM loans",Long.class));
        assertEquals(timestamps,jdbc.queryForList("SELECT returned_at FROM loans WHERE copy_id=13000 ORDER BY id"));
    }
    @Test @Order(7) void queryPlansAndEndpointTiming() throws Exception {
        String index="CREATE INDEX ix_loans_member_current ON loans(member_id, borrowed_at DESC, id DESC) INCLUDE (copy_id,due_at) WHERE returned_at IS NULL";
        String before,after;double[] beforeTimes,afterTimes;
        jdbc.execute("DROP INDEX ix_loans_member_current");
        try {
            jdbc.execute("ANALYZE");
            before=plan();beforeTimes=measure();
        } finally {jdbc.execute(index);}
        jdbc.execute("ANALYZE");
        after=plan();afterTimes=measure();
        assertTrue(after.contains("ix_loans_member_current"),after);
        assertTrue(afterTimes[1]<200,"Warm HTTP p95 exceeded 200ms: "+afterTimes[1]);
        String report="""
            # Measured query plans and API timings

            Generated by `mvn verify`, using real embedded PostgreSQL and the running HTTP API.
            Each sample requests `/api/v1/members/42/loans/current?limit=100&offset=0`.
            Each phase has 10 warmup requests, then 100 sequential timed requests (one client, loopback HTTP).
            Times include HTTP, validation, member lookup, database joins and JSON serialisation.
            Connection pool size: 5. No artificial planner settings; ANALYZE used before each plan.
            Before phase drops only the performance index; primary/foreign-key structure and active-copy uniqueness remain.
            No concurrent load during measurement. These are local warm measurements, not public internet/cold-start guarantees.

            """;
        report+="Environment: "+System.getProperty("os.name")+" "+System.getProperty("os.arch")+", Java "+System.getProperty("java.version")+", CPUs "+Runtime.getRuntime().availableProcessors()+".\n\n";
        report+="PostgreSQL: "+jdbc.queryForObject("SELECT version()",String.class)+"\n\n";
        report+="Loan rows: "+jdbc.queryForObject("SELECT count(*) FROM loans",Long.class)+" (12,000 deterministic seeded loans plus test-created records). Member 42 has 2 current loans.\n\n";
        report+="| Phase | HTTP p50 ms | HTTP p95 ms | HTTP max ms |\n| --- | ---: | ---: | ---: |\n";
        report+=String.format(java.util.Locale.ROOT,"| Before | %.3f | %.3f | %.3f |%n| After | %.3f | %.3f | %.3f |%n%n",beforeTimes[0],beforeTimes[1],beforeTimes[2],afterTimes[0],afterTimes[1],afterTimes[2]);
        report+="## Before performance index\n\n```text\n"+before+"\n```\n\n## After performance index\n\n```text\n"+after+"\n```\n";
        Path output=Path.of("target/performance.md");Files.createDirectories(output.getParent());Files.writeString(output,report);
    }
    String plan() {
        return String.join("\n",jdbc.query("EXPLAIN (ANALYZE, BUFFERS) "+LoanRepository.CURRENT_QUERY,
                (rs,row)->rs.getString(1),42L,101,0));
    }
    double[] measure() throws Exception {
        for(int i=0;i<10;i++) assertEquals(200,get("/api/v1/members/42/loans/current?limit=100&offset=0").statusCode());
        double[] times=new double[100];
        for(int i=0;i<100;i++) {
            long start=System.nanoTime();
            var response=get("/api/v1/members/42/loans/current?limit=100&offset=0");
            times[i]=(System.nanoTime()-start)/1_000_000.0;
            assertEquals(200,response.statusCode());assertEquals(2,json.readTree(response.body()).get("items").size());
        }
        Arrays.sort(times);return new double[]{times[49],times[94],times[99]};
    }
}
