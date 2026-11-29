package com.socialgraph.service;

import com.socialgraph.model.User;
import org.neo4j.driver.Driver;
import org.neo4j.driver.Session;

import java.util.List;
import java.util.Map;

import static com.socialgraph.service.UserMapper.USER_FIELDS;
import static com.socialgraph.service.UserMapper.normalizeUsername;

/**
 * UC-12 Explore popular users: everyone ranked by follower count
 * (incoming FOLLOWS relationships), most-followed first, one page at a time.
 */
public class PopularUsersService {

    /** A ranked user, their follower count, and whether "me" follows them. */
    public record PopularUser(User user, long followers, boolean following) {}

    private static final int MAX_PAGE_SIZE = 100;

    private final Driver driver;

    public PopularUsersService(Driver driver) {
        this.driver = driver;
    }

    public List<PopularUser> getPopularUsers(String currentUsername, int page, int pageSize) {
        int size = Math.max(1, Math.min(pageSize, MAX_PAGE_SIZE));
        long skip = (long) Math.max(0, page) * size;

        // COUNT { } reads each node's stored degree, so ranking 80k users is fast.
        String query = """
            MATCH (u:User)
            WHERE u.username IS NOT NULL
            WITH u, COUNT { (u)<-[:FOLLOWS]-() } AS followerCount
            ORDER BY followerCount DESC, u.username
            SKIP $skip LIMIT $limit
            MATCH (me:User {username: $me})
            RETURN %s,
                   followerCount,
                   EXISTS { (me)-[:FOLLOWS]->(u) } AS following
            ORDER BY followerCount DESC, username""".formatted(USER_FIELDS);

        Map<String, Object> params = Map.of(
            "me", normalizeUsername(currentUsername),
            "skip", skip,
            "limit", size
        );

        try (Session session = driver.session()) {
            return session.executeRead(tx ->
                tx.run(query, params).list(row -> new PopularUser(
                    UserMapper.toUser(row),
                    row.get("followerCount").asLong(),
                    row.get("following").asBoolean()
                ))
            );
        }
    }

    public long countUsers() {
        try (Session session = driver.session()) {
            return session.executeRead(tx ->
                tx.run("MATCH (u:User) WHERE u.username IS NOT NULL RETURN count(u) AS total")
                  .single().get("total").asLong()
            );
        }
    }
}
