package dev.aktus.coresmp.core.db;

import java.util.List;
import java.util.function.Function;

/**
 * One schema change. Migrations run in version order, each in its own transaction, and are recorded in
 * {@code coresmp_schema} so they never run twice. Never edit a released migration: add a new one.
 */
public record Migration(int version, String description, Function<Dialect, List<String>> statements) {
}
