# High-Throughput (1M/min) Login API Architecture & Implementation Guide

Welcome! This repository implements a production-grade, high-throughput Login API using **Kotlin, Spring Boot 3/4, Java 17/21, and MySQL**. It is designed to demonstrate "world-level" backend architecture capable of handling **1 million requests per minute** (~16,667 requests per second).

This guide is structured to teach students the core principles of high-concurrency systems design, identifying bottlenecks, and applying modern software engineering patterns to solve them.

---

## 1. System Architecture

The following diagram illustrates how the system scales to handle millions of requests:

![System Architecture](system_architecture.png)

<details>
<summary><b>Show Raw Mermaid Code</b></summary>

```mermaid
graph TD
    Client[Client Requests <br> 16,667 req/sec] --> LB[Load Balancer / Reverse Proxy <br> Nginx / AWS ALB]
    LB --> RateLimit[Rate Limiter <br> Redis Token Bucket]
    
    subgraph API Cluster (Horizontal Scaling)
        API1[Spring Boot App Instance 1 <br> Virtual Threads Enabled]
        API2[Spring Boot App Instance 2 <br> Virtual Threads Enabled]
        APIN[Spring Boot App Instance N <br> Virtual Threads Enabled]
    end
    
    RateLimit --> API1
    RateLimit --> API2
    RateLimit --> APIN
    
    subgraph Database Layer
        DB_Write[(MySQL Master <br> Writes / Registration)]
        DB_Read[(MySQL Replica <br> Read Lookups)]
        Cache[(Redis Cache <br> Token Blacklist / Rate Limits)]
    end
    
    API1 --> Cache
    API1 --> DB_Read
    API1 --> DB_Write
    API2 --> Cache
    API2 --> DB_Read
    API2 --> DB_Write
    APIN --> Cache
    APIN --> DB_Read
    APIN --> DB_Write
```

</details>

---

## 2. Mathematical Breakdown: What is 1M Requests/Minute?

To design a system, we must first understand the numbers:
- **1,000,000 requests per minute** = 1,000,000 / 60 ≈ **16,667 requests per second (RPS)**.
- If average API response time (Latency) is **100ms** (0.1 seconds):
  - Concurrency = RPS × Latency
  - Concurrency = 16,667 × 0.1 ≈ **1,667 concurrent active requests** at any given millisecond.
- If average latency increases to **1 second** (e.g., due to a database bottleneck):
  - Concurrency = 16,667 × 1 = **16,667 concurrent active requests** at any given millisecond.

---

## 3. The 4 Bottlenecks of a Login API

To handle 16.7k RPS, we must address the four main bottlenecks:

### 1. Thread Exhaustion (I/O Bound)
- **Problem**: Traditional Java applications use the **Thread-per-Request** model. Standard Tomcat has a thread pool size of 200. If we have 1,667 concurrent requests, 1,467 requests will be blocked waiting for a thread, causing timeout errors (HTTP 504 Gateway Timeout).
- **Solution**: **Java 21 Virtual Threads**. Virtual threads are lightweight threads managed by the JVM, not the OS. They use a very small memory footprint (~a few hundred bytes vs 1MB for OS threads). When a thread waits for a database or network query, the JVM "mounts" another virtual thread on the CPU. This allows a single server to handle tens of thousands of concurrent connections.

### 2. Password Hashing (CPU Bound)
- **Problem**: Secure password hashing algorithms like **BCrypt** are designed to be slow (CPU-bound) to prevent brute-force attacks. Hashing a password with BCrypt (log rounds = 10) takes about **50ms - 80ms** of pure CPU execution time. A single CPU core can verify at most ≈ 15 to 20 passwords per second.
- **To handle 16,667 RPS**:
  - We need 16,667 / 15 ≈ **1,111 CPU cores** dedicated to BCrypt hashing!
- **Solution**: We must **horizontally scale** the stateless API servers. The CPU work is distributed across multiple instances behind a Round-Robin Load Balancer. We *never* use weak hashing (like MD5 or SHA-256 without salt/rounds) just for speed, as it leaves user credentials vulnerable.

### 3. Database Connection Starvation (I/O Bound)
- **Problem**: Opening a TCP connection to MySQL takes time (~5-10ms). If 16.7k requests try to open connections simultaneously, the database will crash.
- **Solution**: **HikariCP Connection Pool**. We configure a persistent pool size (e.g. 50 connections). The connections are reused instantly. Virtual threads block efficiently waiting for connections without blocking physical thread carriers.
- **Indexing**: Lookups must be fast. We added a `unique index` on the `email` column of the `users` table. This changes query complexity from O(N) (table scan) to O(1) (index lookup).

### 4. Stateful Session Storage (Memory Bound)
- **Problem**: Storing session IDs in the server's memory (e.g., standard HttpSession) means requests from the same user must always hit the same server ("sticky sessions"), making load balancing fragile.
- **Solution**: **Stateless JWT (JSON Web Tokens)**. Upon successful login, the server issues a digitally signed JWT. The client stores it and sends it in the `Authorization` header. The API verifies the signature locally in microseconds without querying the database or shared sessions.

---

## Deep Dive: How BCrypt Works & Why It's Secure

To teach students why BCrypt is chosen over standard algorithms, use this breakdown:

### 1. The Anatomy of a BCrypt Hash
When a user registers, BCrypt generates a hash that looks like this:
```text
 $2a$10$N9qo8uLOickgx2YMRZoMyeiWRNSS8xVfS.ZfC5c0mC8w56pD.9Sui
 \_/ \_/ \____________________/\_____________________________/
  |   |             |                        |
Version Cost      Salt (22 chars)          Hash/Checksum (31 chars)
```
- **Version (`$2a$`)**: Identifies the BCrypt algorithm version.
- **Cost / Work Factor (`10`)**: The strength parameter. It dictates the number of hashing rounds as 2^cost. For a cost of `10`, the algorithm executes 2^10 = 1024 key expansion rounds.
- **Salt (`N9qo8uLOickgx2YMRZoMye`)**: A cryptographically secure random string automatically generated by BCrypt for each password.
- **Hash/Checksum**: The final encrypted result using the password and the salt.

### 2. Why is Salting Critical?
If two users choose the same password (e.g., `Password123`), a simple hash function like SHA-256 will output the exact same string. An attacker could precompute hashes for common passwords (a **Rainbow Table**) and look up passwords instantly.
- BCrypt generates a **unique salt for every registration**.
- Even if two users have the same password, their BCrypt hashes will be completely different.
- The salt is stored directly inside the output hash string, so the server knows which salt to use during verification.

### 3. The Adaptive Work Factor (Scaling Security)
Unlike static algorithms, BCrypt is **intentionally slow**.
- A CPU can compute a SHA-256 hash in less than a microsecond, allowing an attacker with a GPU to guess **billions** of passwords per second.
- BCrypt lets developers increase the cost parameter. If hardware gets 2x faster, we simply increase the cost from `10` to `11` (2^11 = 2048 rounds) to double the execution time, neutralizing the hardware advancement.

### 4. Verification Flow
When a user logs in, the authentication flow is:
1. The server fetches the user's stored BCrypt hash from MySQL.
2. The server extracts the salt and cost from the stored hash.
3. The server hashes the raw input password using the extracted salt and cost.
4. The server performs a **constant-time string comparison** between the newly generated hash and the stored hash. If they match, the login is successful.

---

## 4. Software Design & Package Architecture

The code is organized into a modular, clean architecture following standard enterprise design patterns:

### Package Structure
```text
src/main/kotlin/com/varun/demo/
 ├── controller/
 │    └── AuthController.kt         # REST Endpoints (routing and HTTP responses)
 ├── service/
 │    └── AuthService.kt            # Core auth logic (password matching & registration)
 ├── repository/
 │    └── UserRepository.kt         # Data Access Layer (Spring Data JPA)
 ├── model/
 │    └── User.kt                   # Database Entity (MySQL Users table schema)
 ├── dto/
 │    └── AuthDto.kt                # Data Transfer Objects (Request/Response payloads)
 ├── security/
 │    ├── SecurityConfig.kt         # Security filters, CORS/CSRF, BCrypt bean
 │    └── JwtUtils.kt               # Token utility (signing and verifying JWTs)
 └── exception/
      └── GlobalExceptionHandler.kt # Unified error mapping (e.g., HTTP 400 validation failures)
```

### Request Processing Flow
This sequence shows the path of a login request from the client to the database:

```mermaid
sequenceDiagram
    autonumber
    actor Client
    participant AuthController as AuthController
    participant GlobalExceptionHandler as GlobalExceptionHandler
    participant AuthService as AuthService
    participant PasswordEncoder as PasswordEncoder
    participant UserRepository as UserRepository
    participant JwtUtils as JwtUtils
    database MySQL as MySQL

    Client->>AuthController: POST /api/auth/login (LoginRequest)
    Note over AuthController: Validation occurs (@Valid)
    
    alt Request Body is Invalid (e.g. malformed email)
        AuthController-->>GlobalExceptionHandler: Throws Validation Exception
        GlobalExceptionHandler-->>Client: Returns HTTP 400 + Formatted Errors Map
    else Request Body is Valid
        AuthController->>AuthService: login(request)
        AuthService->>UserRepository: findByEmail(email)
        UserRepository->>MySQL: SELECT * FROM users WHERE email = ?
        MySQL-->>UserRepository: Returns User Entity (or null)
        UserRepository-->>AuthService: Returns User Entity (or null)
        
        Note over AuthService: If user null, throws BadCredentialsException
        
        AuthService->>PasswordEncoder: matches(password, passwordHash)
        Note over PasswordEncoder: BCrypt verification (CPU bound)
        PasswordEncoder-->>AuthService: Returns boolean (match status)
        
        Note over AuthService: If false, throws BadCredentialsException
        
        AuthService->>JwtUtils: generateToken(email)
        JwtUtils-->>AuthService: Returns JWT String
        AuthService-->>AuthController: Returns AuthResponse (token, email, name)
        AuthController-->>Client: Returns HTTP 200 + AuthResponse payload
    end
```

---

## 5. Codebase Highlights & Tuning

### Java 17 & 21 Dual Compatibility
For educational environments, the project is configured to build on **Java 17**, while remaining fully compatible with **Java 21** virtual threads in production.
- **Java 17 (Local Dev/Test)**: Standard platform thread model.
- **Java 21 (Production Deploy)**: In [application.properties](file:///Users/varun/Documents/workspace-spring-tools-for-eclipse-5.1.1.RELEASE/kotliapi/src/main/resources/application.properties), uncomment the virtual threads configuration to toggle high concurrency:
  ```properties
  spring.threads.virtual.enabled=true
  ```

### O(1) Database Indexing
Ensures table lookups do not lock the database under high request loads:
```kotlin
@Table(
    name = "users",
    indexes = [
        Index(name = "idx_user_email", columnList = "email", unique = true)
    ]
)
```

### Connection Pool Tuning (HikariCP)
Optimized in `application.properties` to avoid database connection starvation:
```properties
spring.datasource.hikari.maximum-pool-size=50
spring.datasource.hikari.minimum-idle=10
spring.datasource.hikari.connection-timeout=5000
spring.datasource.hikari.pool-name=HikariPool-LoginAPI
```

### Redis Caching (Database Offloading)
To prevent the login API from querying MySQL on every login check, we use **Spring Cache** backed by **Redis**:
1. **Repository-Level Caching**: Annotating `findByEmail` inside [UserRepository](file:///Users/varun/Documents/workspace-spring-tools-for-eclipse-5.1.1.RELEASE/kotliapi/src/main/kotlin/com/varun/demo/repository/UserRepository.kt) checks Redis first:
   ```kotlin
   @Cacheable(value = ["users"], key = "#email")
   fun findByEmail(email: String): User?
   ```
2. **Stale Cache Eviction**: Annotating `register` inside [AuthService](file:///Users/varun/Documents/workspace-spring-tools-for-eclipse-5.1.1.RELEASE/kotliapi/src/main/kotlin/com/varun/demo/service/AuthService.kt) evicts any stale entries:
   ```kotlin
   @CacheEvict(value = ["users"], key = "#request.email")
   fun register(request: RegisterRequest): AuthResponse
   ```
3. **JSON Serializer Config**: Formatted in [CacheConfig](file:///Users/varun/Documents/workspace-spring-tools-for-eclipse-5.1.1.RELEASE/kotliapi/src/main/kotlin/com/varun/demo/config/CacheConfig.kt) to serialize Java/Kotlin entities as human-readable JSON strings in Redis rather than raw binary blobs.
4. **H2 Offline Test Fallback**: In `src/test/resources/application.properties`, we override `spring.cache.type=none` to ensure that Maven unit tests do not fail if a local Redis server is not running during local builds.

---

## 6. How to Run & Test (Teaching Guide)

To help students learn hands-on, the project runs tests in a self-contained in-memory database configuration, but connects to MySQL for production runs.

### Step 1: Run the Automated Tests (Mock-Free & In-Memory H2)
No external database is required to compile and test the codebase. We configured the test profile to run against H2:
```bash
./mvnw clean test
```

### Step 2: Configure & Run with MySQL
1. Connect to MySQL locally and create the schema:
   ```sql
   CREATE DATABASE login_db;
   ```
2. Run the application:
   ```bash
   ./mvnw spring-boot:run
   ```

### Step 3: Register a Test User
Use `curl` to register a user:
```bash
curl -X POST http://localhost:8080/api/auth/register \
  -H "Content-Type: application/json" \
  -d '{
    "email": "student@example.com",
    "password": "password123",
    "name": "Alex Student"
  }'
```

### Step 4: Login to Get the JWT
Test credentials matching:
```bash
curl -X POST http://localhost:8080/api/auth/login \
  -H "Content-Type: application/json" \
  -d '{
    "email": "student@example.com",
    "password": "password123"
  }'
```
Response:
```json
{
  "token": "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiJzdHVkZW50QGV4YW1wbGUuY29tIiwiaWF0IjoxNzE4Mzg3MTI4LCJleHAiOjE3MTgzOTA3Mjh9...",
  "tokenType": "Bearer",
  "email": "student@example.com",
  "name": "Alex Student"
}
```

---

## 7. Next-Level Production Architectures

Teach your students that a single API node has physical constraints. At a "world-level" scale (16.7k RPS), the architecture is scaled out using:
1. **API Gateway Rate Limiting**: Limit brute-force attacks at the gateway (using Token Bucket algorithm via Redis) before they consume CPU cycles hashing passwords on the backend.
2. **Caching Active Passwords**: Store valid login tokens and cacheable user states in a distributed **Redis Cache** to avoid database connection pool overhead.
3. **Database Read Replicas**: Configure Spring's routing datasource to send all query lookups (`AuthService.login` read-only transactions) to MySQL read-replicas, while using the master database only for registrations (`AuthService.register`).
4. **Horizontal Pod Autoscaling**: Deploy the stateless API nodes on Kubernetes (EKS/GKE), scaling pods dynamically based on CPU utilization as hashing operations spike.
