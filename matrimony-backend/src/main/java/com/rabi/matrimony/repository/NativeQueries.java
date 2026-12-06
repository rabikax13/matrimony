package com.rabi.matrimony.repository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.NonUniqueResultException;
import jakarta.persistence.Query;
import jakarta.persistence.Tuple;
import org.hibernate.query.NativeQuery;
import org.springframework.stereotype.Repository;

import java.lang.reflect.Constructor;
import java.lang.reflect.RecordComponent;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Repository
public class NativeQueries {

    private final EntityManager entityManager;

    NativeQueries(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    @SuppressWarnings("unchecked")
    public <T> List<T> rows(Class<T> projection, String sql, Map<String, ?> parameters) {
        if (!projection.isRecord()) {
            List<?> results = bind(entityManager.createNativeQuery(sql, projection), parameters).getResultList();
            return results.stream().map(value -> projection.cast(convert(value, projection))).toList();
        }
        // Hibernate reads PostgreSQL timestamptz as Instant and varchar-backed enums as strings.
        // Normalize these values before invoking the record's canonical constructor in SQL column order.
        Class<?>[] types = Arrays.stream(projection.getRecordComponents()).map(RecordComponent::getType)
                .toArray(Class<?>[]::new);
        Constructor<T> constructor = recordConstructor(projection, types);
        List<Tuple> results = bind(entityManager.createNativeQuery(sql, Tuple.class), parameters).getResultList();
        return results.stream().map(row -> instantiate(constructor, types, row.toArray())).toList();
    }

    private static <T> Constructor<T> recordConstructor(Class<T> projection, Class<?>[] types) {
        try {
            Constructor<T> constructor = projection.getDeclaredConstructor(types);
            constructor.setAccessible(true);
            return constructor;
        } catch (NoSuchMethodException failure) {
            throw new IllegalArgumentException("No canonical constructor for " + projection.getName(), failure);
        }
    }

    private static <T> T instantiate(Constructor<T> constructor, Class<?>[] types, Object[] values) {
        if (values.length != types.length) {
            throw new IllegalArgumentException("Unexpected native query column count for " + constructor.getName());
        }
        Object[] arguments = new Object[values.length];
        for (int i = 0; i < values.length; i++) {
            arguments[i] = convert(values[i], types[i]);
        }
        try {
            return constructor.newInstance(arguments);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalArgumentException("Cannot instantiate " + constructor.getName(), failure);
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Object convert(Object value, Class<?> target) {
        if (value instanceof Instant instant && target == OffsetDateTime.class) return instant.atOffset(ZoneOffset.UTC);
        if (value instanceof OffsetDateTime dateTime && target == Instant.class) return dateTime.toInstant();
        if (value instanceof Timestamp timestamp && target == OffsetDateTime.class) {
            return timestamp.toInstant().atOffset(ZoneOffset.UTC);
        }
        if (value instanceof Timestamp timestamp && target == Instant.class) return timestamp.toInstant();
        if (value instanceof Date date && target == LocalDate.class) return date.toLocalDate();
        if (target.isEnum() && value instanceof String name) return Enum.valueOf((Class) target, name);
        if (value instanceof Short number && (target == int.class || target == Integer.class)) return number.intValue();
        return value;
    }

    public <T> Optional<T> one(Class<T> projection, String sql, Map<String, ?> parameters) {
        List<T> rows = rows(projection, sql, parameters);
        if (rows.size() > 1) {
            throw new NonUniqueResultException("Expected at most one row");
        }
        return rows.isEmpty() ? Optional.empty() : Optional.ofNullable(rows.getFirst());
    }

    public int update(String sql, Map<String, ?> parameters) {
        return bind(entityManager.createNativeQuery(sql), parameters).executeUpdate();
    }

    public static OffsetDateTime timestamp(Tuple row, String column) {
        return (OffsetDateTime) convert(row.get(column), OffsetDateTime.class);
    }

    public static LocalDate date(Tuple row, String column) {
        return (LocalDate) convert(row.get(column), LocalDate.class);
    }

    private static Query bind(Query query, Map<String, ?> parameters) {
        parameters.forEach((name, value) -> {
            if (value instanceof NullParameter nullable) {
                query.unwrap(NativeQuery.class).setParameter(name, null, nullable.type());
            } else {
                query.setParameter(name, value);
            }
        });
        return query;
    }

    public static <T> Object nullable(T value, Class<T> type) {
        return value == null ? new NullParameter(type) : value;
    }

    private record NullParameter(Class<?> type) {}

    public static Map<String, Object> params(Object... entries) {
        Map<String, Object> parameters = new LinkedHashMap<>();
        for (int index = 0; index < entries.length; index += 2) {
            parameters.put((String) entries[index], entries[index + 1]);
        }
        return parameters;
    }
}
