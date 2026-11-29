package com.socialgraph.service;

import com.socialgraph.model.User;
import org.neo4j.driver.Record;

import java.util.Locale;

/**
 * Shared helpers for turning Neo4j rows into {@link User} objects.
 *
 * Every query that returns users aliases the node as {@code u} and
 * returns {@link #USER_FIELDS}, so one mapper works for all services.
 * The password hash is never part of these fields.
 */
final class UserMapper {

    /** Public profile fields for a node bound to the variable {@code u}. */
    static final String USER_FIELDS = """
        u.username AS username,
        coalesce(u.name, u.username) AS name,
        coalesce(u.email, '') AS email,
        coalesce(u.bio, '') AS bio""";

    private UserMapper() {
    }

    /** Builds a User from a row that contains USER_FIELDS. */
    static User toUser(Record row) {
        return new User(
            row.get("username").asString(),
            row.get("name").asString(),
            row.get("email").asString(),
            "",
            row.get("bio").asString()
        );
    }

    /**
     * Usernames are stored in lowercase, so every lookup goes
     * through this method. Throws when the value is missing.
     */
    static String normalizeUsername(String username) {
        if (username == null || username.isBlank()) {
            throw new IllegalArgumentException("Username is required.");
        }
        String value = username.trim().toLowerCase(Locale.ROOT);
        if (value.startsWith("@")) {
            value = value.substring(1);
        }
        return value;
    }
}
