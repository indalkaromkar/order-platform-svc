# Dependencies

Every dependency of `order-platform-svc`, why it is there and the version that Maven resolved.
The versions below come from `./mvnw dependency:list` on the current build.

## Build plugins

| Plugin | Version | Why |
| --- | --- | --- |
| `spring-boot-maven-plugin` | 4.1.3 | Packages the executable jar and binds `spring-boot:run`. The version is inherited from the Boot parent. |
| `maven-compiler-plugin` (Boot managed) | 3.14.x | Compiles with `release 21`. The MapStruct and Lombok annotation processors are configured here. |
| `maven-surefire-plugin` (Boot managed) | 3.5.x | Runs the unit and slice tests. |
| `maven-failsafe-plugin` (Boot managed) | 3.5.x | Runs the `*IT` integration tests during `verify`. |
| `jacoco-maven-plugin` | 0.8.16 | Collects the coverage and enforces the >= 85 % line coverage on the `domain` and `service` packages. |

## Runtime dependencies

| Dependency | Version | Why |
| --- | --- | --- |
| `spring-boot-starter-webmvc` | 4.1.3 | Spring MVC, Tomcat and the JSON layer. Boot 4 splits the web starter; `webmvc` is the MVC flavour. |
| `spring-boot-starter-validation` | 4.1.3 | Jakarta Bean Validation for the request bodies (`@Valid` on the controllers). |
| `spring-boot-starter-data-mongodb` | 4.1.3 | Spring Data MongoDB: repositories, `MongoTemplate`, auditing, index mapping. |
| `spring-boot-starter-actuator` | 4.1.3 | Health, info, metrics and the Prometheus endpoint. |
| `micrometer-registry-prometheus` | 1.17.3 | Exports the Micrometer counters (`orders.created`, `orders.exchanged`, `orders.rejected`) in the Prometheus format. |
| `springdoc-openapi-starter-webmvc-ui` | 3.2.1 | OpenAPI 3.1 document at `/api-docs` and the Swagger UI at `/swagger-ui.html`. Version 3.x is the line that supports Boot 4 and Jackson 3. |
| `mapstruct` | 1.6.3 | Generates the mapper between the request/response DTOs and the domain model. `unmappedTargetPolicy = ERROR` keeps a mapping gap from compiling silently. |
| `lombok` | 1.18.48 (`provided`) | Removes the boilerplate of the value objects (`@Data`, `@Builder`, `@NoArgsConstructor`, `@AllArgsConstructor`). |
| `lombok-mapstruct-binding` | 0.2.0 (`provided`) | Makes the Lombok-generated builder visible to MapStruct, so the generated mapper does not need a hand-written constructor call. |
| `spring-boot-configuration-processor` | 4.1.3 (`optional`) | Generates the metadata for `OrderProperties`, `OrderReturnProperties` and `OrderExchangeProperties`, so the IDE knows the keys. |

### Transitive versions worth knowing

| Artifact | Version | Note |
| --- | --- | --- |
| `tools.jackson.core:jackson-databind` | 3.1.8 | Jackson **3**, pulled in by the Boot starter. The annotations stay on `com.fasterxml.jackson.annotation` 2.21. |
| `org.springframework:spring-webmvc` | 7.0.11 | Spring Framework 7, pulled in by Boot 4.1.3. |
| `org.mongodb:mongodb-driver-sync` | 5.8.1 | The MongoDB Java driver. |
| `org.springframework.data:spring-data-mongodb` | 5.1.3 | The Spring Data MongoDB version that matches Boot 4.1.3. |
| `org.hibernate.validator:hibernate-validator` | 9.1.6.Final | The Jakarta Validation implementation. |
| `io.micrometer:micrometer-core` | 1.17.3 | The metrics core. |
| `io.swagger.core.v3:swagger-core` | 3.0.0 | The OpenAPI model, pulled in by springdoc. |

## Test dependencies

| Dependency | Version | Why |
| --- | --- | --- |
| `spring-boot-starter-test` | 4.1.3 | JUnit 5, AssertJ, Mockito and the Spring test utilities. |
| `spring-boot-starter-webmvc-test` | 4.1.3 | The Boot 4 MVC slice test starter: `@WebMvcTest` and `@AutoConfigureMockMvc` from `org.springframework.boot.webmvc.test.autoconfigure`. |
| `spring-boot-starter-data-mongodb-test` | 4.1.3 | The Spring Data MongoDB test support. |
| `de.flapdoodle.embed:de.flapdoodle.embed.mongo` | 4.33.0 | The embedded MongoDB fallback for the integration tests, used when no local `mongod` is installed. |
| `org.junit.jupiter:junit-jupiter` | 6.0.3 | The test framework. |
| `org.mockito:mockito-core` / `mockito-junit-jupiter` | 5.23.0 | Mocks for the unit and slice tests. |
| `org.assertj:assertj-core` | 3.27.7 | The fluent assertions. |

## Notes

- No Spring Security: v1 is an internal service behind the cluster network. The seam for a future
  OAuth2 resource server is described in [`ASSUMPTIONS.md`](ASSUMPTIONS.md).
- The version of the Boot parent is the single source of truth for every managed dependency; only
  MapStruct, Lombok, springdoc and flapdoodle carry an explicit version in `pom.xml`.
- No dependency was removed from the tree by hand; `dependency:list` above is the resolved tree.
