package com.socialgraph.service;

import com.socialgraph.model.User;
import org.neo4j.driver.Driver;
import org.neo4j.driver.Session;

import java.util.List;
import java.util.Locale;
import java.util.Map;

import static com.socialgraph.service.UserMapper.USER_FIELDS;
import static com.socialgraph.service.UserMapper.normalizeUsername;

/**
 * UC-10 View all users and UC-11 Search users.
 *
 * An empty search text matches everyone, so "View All Users" is the
 * same query with no filter. Results are paged because the dataset
 * has more than 80,000 users.
 */
public class UserSearchService {

    /** A user plus whether the logged-in user already follows them. */
    public record UserSearchResult(User user, boolean following) {}

    private static final int MAX_PAGE_SIZE = 100;

    // Case-insensitive partial match on name or username.
    private static final String MATCH_FILTER = """
        MATCH (u:User)
        WHERE u.username IS NOT NULL
          AND (toLower(coalesce(u.name, '')) CONTAINS $search
               OR u.username CONTAINS $search)""";

    private final Driver driver;

    public UserSearchService(Driver driver) {
        this.driver = driver;
    }

    private static String normalizeSearch(String text) {
        String value = text == null ? "" : text.trim().toLowerCase(Locale.ROOT);
        return value.startsWith("@") ? value.substring(1) : value;
    }

    /** One page of matching users, sorted by username, with follow status. */
    public List<UserSearchResult> searchWithFollowStatus(
            String currentUsername, String searchText, int page, int pageSize) {

        int size = Math.max(1, Math.min(pageSize, MAX_PAGE_SIZE));
        long skip = (long) Math.max(0, page) * size;

        String query = MATCH_FILTER + """

            WITH u
            ORDER BY u.username
            SKIP $skip LIMIT $limit
            MATCH (me:User {username: $me})
            RETURN %s,
                   EXISTS { (me)-[:FOLLOWS]->(u) } AS following
            ORDER BY username""".formatted(USER_FIELDS);

        Map<String, Object> params = Map.of(
            "me", normalizeUsername(currentUsername),
            "search", normalizeSearch(searchText),
            "skip", skip,
            "limit", size
        );

        try (Session session = driver.session()) {
            return session.executeRead(tx ->
                tx.run(query, params).list(row -> new UserSearchResult(
                    UserMapper.toUser(row),
                    row.get("following").asBoolean()
                ))
            );
        }
    }

    /** Number of users matching the search text (all users when empty). */
    public long countUsers(String searchText) {
        try (Session session = driver.session()) {
            return session.executeRead(tx ->
                tx.run(MATCH_FILTER + "\nRETURN count(u) AS total",
                       Map.of("search", normalizeSearch(searchText)))
                  .single().get("total").asLong()
            );
        }
    }
}
