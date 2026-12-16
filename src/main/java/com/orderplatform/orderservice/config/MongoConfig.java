package com.orderplatform.orderservice.config;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.mongodb.autoconfigure.MongoClientSettingsBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.convert.converter.Converter;
import org.springframework.data.mongodb.config.EnableMongoAuditing;
import org.springframework.data.mongodb.core.convert.MongoCustomConversions;

import com.mongodb.MongoClientSettings.Builder;

/**
 * Mongo conversion rules.
 *
 * <ul>
 *   <li>{@code BigDecimal} is stored as BSON {@code Decimal128} instead of the default String, so
 *       money keeps its numeric type and can be aggregated on the server side.</li>
 *   <li>{@code LocalDate} is stored as an ISO {@code yyyy-MM-dd} string. The default Spring Data
 *       conversion goes through {@code java.util.Date} and is therefore sensitive to the JVM time
 *       zone; storing the literal date removes that dependency entirely.</li>
 * </ul>
 *
 * <p>The auditing is enabled here and not on the application class, so a web slice test does not
 * need a Mongo mapping context.
 */
@Configuration(proxyBeanMethods = false)
@EnableMongoAuditing(auditorAwareRef = "auditorAware")
public class MongoConfig {

    private static final DateTimeFormatter ISO_DATE = DateTimeFormatter.ISO_LOCAL_DATE;

    @Bean
    public MongoCustomConversions mongoCustomConversions() {
        return MongoCustomConversions.create(adapter -> adapter
                .bigDecimal(MongoCustomConversions.BigDecimalRepresentation.DECIMAL128)
                .registerConverter(new LocalDateToIsoStringConverter())
                .registerConverter(new IsoStringToLocalDateConverter()));
    }

    static final class LocalDateToIsoStringConverter implements Converter<LocalDate, String> {
        @Override
        public String convert(LocalDate source) {
            return source == null ? null : source.format(ISO_DATE);
        }
    }

    static final class IsoStringToLocalDateConverter implements Converter<String, LocalDate> {
        @Override
        public LocalDate convert(String source) {
            return source == null ? null : LocalDate.parse(source, ISO_DATE);
        }
    }

    /**
     * Checks the connection string before the driver is built. Without it a missing
     * {@code MONGODB_URI} surfaces as an opaque driver error; with it the operator is told which
     * variable is missing.
     */
    @Bean
    public MongoUriGuard mongoUriGuard(@Value("${spring.mongodb.uri:}") String uri) {
        return new MongoUriGuard(uri);
    }

    /** The validated connection string. */
    public record MongoUriGuard(String uri) implements MongoClientSettingsBuilderCustomizer {

        public MongoUriGuard {
            if (uri == null || uri.isBlank()
                    || !(uri.startsWith("mongodb://") || uri.startsWith("mongodb+srv://"))) {
                throw new IllegalStateException("MONGODB_URI is not set to a valid MongoDB connection string. "
                        + "It must start with 'mongodb://' or 'mongodb+srv://'.");
            }
        }

        @Override
        public void customize(Builder builder) {
            // Nothing to customise: the guard only validates the connection string.
        }
    }
}
