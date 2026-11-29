package com.socialgraph.service;

import com.socialgraph.model.User;
import org.neo4j.driver.Driver;
import org.neo4j.driver.Record;
import org.neo4j.driver.Session;

import java.util.List;
import java.util.Map;

import static com.socialgraph.service.UserMapper.USER_FIELDS;
import static com.socialgraph.service.UserMapper.normalizeUsername;

/**
 * Neo4j implementation of the social graph use cases.
 * All graph logic is written in Cypher; Java only validates input
 * and turns rows into objects.
 */
public class Neo4jSocialGraphService implements SocialGraphService {

    private final Driver driver;

    public Neo4jSocialGraphService(Driver driver) {
        this.driver = driver;
    }

    // ---------------------------------------------------------------
    // Small query helpers
    // ---------------------------------------------------------------

    private List<User> readUsers(String query, Map<String, Object> params) {
        try (Session session = driver.session()) {
            return session.executeRead(tx ->
                tx.run(query, params).list(UserMapper::toUser)
            );
        }
    }

    private Record readSingle(String query, Map<String, Object> params) {
        try (Session session = driver.session()) {
            return session.executeRead(tx -> tx.run(query, params).single());
        }
    }

    private void requireExists(String username) {
        if (!userExists(username)) {
            throw new IllegalArgumentException(
                "User not found: @" + normalizeUsername(username)
            );
        }
    }

    @Override
    public boolean userExists(String username) {
        return readSingle("""
            OPTIONAL MATCH (u:User {username: $username})
            RETURN u IS NOT NULL AS found""",
            Map.of("username", normalizeUsername(username))
        ).get("found").asBoolean();
    }

    // ---------------------------------------------------------------
    // UC-5 Follow / UC-6 Unfollow
    // ---------------------------------------------------------------

    @Override
    public void follow(String sourceUsername, String targetUsername) {
        String source = normalizeUsername(sourceUsername);
        String target = normalizeUsername(targetUsername);

        if (source.equals(target)) {
            throw new IllegalArgumentException("You cannot follow yourself.");
        }

        Map<String, Object> params = Map.of("source", source, "target", target);

        try (Session session = driver.session()) {
            session.executeWrite(tx -> {
                Record check = tx.run("""
                    OPTIONAL MATCH (a:User {username: $source})
                    OPTIONAL MATCH (b:User {username: $target})
                    RETURN a IS NOT NULL AS sourceFound,
                           b IS NOT NULL AS targetFound,
                           CASE WHEN a IS NULL OR b IS NULL THEN false
                                ELSE EXISTS { (a)-[:FOLLOWS]->(b) }
                           END AS alreadyFollowing""",
                    params
                ).single();

                if (!check.get("sourceFound").asBoolean()) {
                    throw new IllegalArgumentException("User not found: @" + source);
                }
                if (!check.get("targetFound").asBoolean()) {
                    throw new IllegalArgumentException("User not found: @" + target);
                }
                if (check.get("alreadyFollowing").asBoolean()) {
                    throw new IllegalArgumentException(
                        "You already follow @" + target + "."
                    );
                }

                // createdAt marks follows made in the app (dataset follows have none).
                tx.run("""
                    MATCH (a:User {username: $source}), (b:User {username: $target})
                    MERGE (a)-[r:FOLLOWS]->(b)
                    ON CREATE SET r.createdAt = datetime()""",
                    params
                ).consume();
                return null;
            });
        }
    }

    @Override
    public void unfollow(String sourceUsername, String targetUsername) {
        String source = normalizeUsername(sourceUsername);
        String target = normalizeUsername(targetUsername);

        try (Session session = driver.session()) {
            int deleted = session.executeWrite(tx ->
                tx.run("""
                    MATCH (:User {username: $source})-[r:FOLLOWS]->(:User {username: $target})
                    DELETE r""",
                    Map.of("source", source, "target", target)
                ).consume().counters().relationshipsDeleted()
            );

            if (deleted == 0) {
                throw new IllegalArgumentException(
                    "You are not following @" + target + "."
                );
            }
        }
    }

    @Override
    public boolean isFollowing(String sourceUsername, String targetUsername) {
        return readSingle("""
            OPTIONAL MATCH (:User {username: $source})-[r:FOLLOWS]->(:User {username: $target})
            RETURN count(r) > 0 AS following""",
            Map.of(
                "source", normalizeUsername(sourceUsername),
                "target", normalizeUsername(targetUsername)
            )
        ).get("following").asBoolean();
    }

    // ---------------------------------------------------------------
    // UC-7 Following and followers
    // ---------------------------------------------------------------

    @Override
    public List<User> getFollowing(String username) {
        return readUsers("""
            MATCH (:User {username: $username})-[:FOLLOWS]->(u:User)
            RETURN %s
            ORDER BY username""".formatted(USER_FIELDS),
            Map.of("username", normalizeUsername(username))
        );
    }

    @Override
    public List<User> getFollowers(String username) {
        return readUsers("""
            MATCH (u:User)-[:FOLLOWS]->(:User {username: $username})
            RETURN %s
            ORDER BY username""".formatted(USER_FIELDS),
            Map.of("username", normalizeUsername(username))
        );
    }

    @Override
    public FollowCounts getFollowCounts(String username) {
        Record row = readSingle("""
            OPTIONAL MATCH (u:User {username: $username})
            RETURN CASE WHEN u IS NULL THEN 0 ELSE COUNT { (u)<-[:FOLLOWS]-() } END AS followers,
                   CASE WHEN u IS NULL THEN 0 ELSE COUNT { (u)-[:FOLLOWS]->() } END AS following""",
            Map.of("username", normalizeUsername(username))
        );
        return new FollowCounts(
            row.get("followers").asLong(),
            row.get("following").asLong()
        );
    }

    // ---------------------------------------------------------------
    // UC-8 Mutual connections
    // ---------------------------------------------------------------

    @Override
    public List<User> getMutualConnections(String firstUsername, String secondUsername) {
        String first = normalizeUsername(firstUsername);
        String second = normalizeUsername(secondUsername);

        if (first.equals(second)) {
            throw new IllegalArgumentException("Choose two different users.");
        }
        requireExists(first);
        requireExists(second);

        // One graph pattern: both users point at the same node u.
        return readUsers("""
            MATCH (:User {username: $first})-[:FOLLOWS]->(u:User)<-[:FOLLOWS]-(:User {username: $second})
            RETURN DISTINCT %s
            ORDER BY username""".formatted(USER_FIELDS),
            Map.of("first", first, "second", second)
        );
    }

    // ---------------------------------------------------------------
    // UC-9 Friend recommendations (exactly two hops)
    // ---------------------------------------------------------------

    @Override
    public List<Recommendation> getRecommendations(String username, int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 500));

        // Grouping by u lists each candidate once, however many paths reach them.
        // pathCount only orders the list (more paths = stronger suggestion).
        String query = """
            MATCH (me:User {username: $username})-[:FOLLOWS]->(:User)-[:FOLLOWS]->(u:User)
            WHERE u <> me
              AND NOT EXISTS { (me)-[:FOLLOWS]->(u) }
            WITH u, count(*) AS pathCount
            RETURN %s, pathCount
            ORDER BY pathCount DESC, username
            LIMIT $limit""".formatted(USER_FIELDS);

        try (Session session = driver.session()) {
            return session.executeRead(tx ->
                tx.run(query, Map.of(
                    "username", normalizeUsername(username),
                    "limit", safeLimit
                )).list(row -> new Recommendation(
                    UserMapper.toUser(row),
                    row.get("pathCount").asLong()
                ))
            );
        }
    }

    // ---------------------------------------------------------------
    // UC-13 Degrees of separation
    // ---------------------------------------------------------------

    @Override
    public List<User> findShortestPath(String sourceUsername, String targetUsername) {
        String source = normalizeUsername(sourceUsername);
        String target = normalizeUsername(targetUsername);

        requireExists(source);
        requireExists(target);

        if (source.equals(target)) {
            throw new IllegalArgumentException(
                "Enter two different usernames (a user is 0 hops from themselves)."
            );
        }

        // Directed pattern (->): only follows in the forward direction count.
        // UNWIND keeps the node order of the path.
        return readUsers("""
            MATCH (a:User {username: $source}), (b:User {username: $target})
            MATCH p = shortestPath((a)-[:FOLLOWS*1..%d]->(b))
            UNWIND nodes(p) AS u
            RETURN %s""".formatted(MAX_SEPARATION_HOPS, USER_FIELDS),
            Map.of("source", source, "target", target)
        );
    }

    // ---------------------------------------------------------------
    // Dashboard
    // ---------------------------------------------------------------

    @Override
    public GraphStats getGraphStats() {
        long users = readSingle(
            "MATCH (u:User) RETURN count(u) AS total", Map.of()
        ).get("total").asLong();

        // No labels on the end nodes, so Neo4j answers from its count store.
        long follows = readSingle(
            "MATCH ()-[r:FOLLOWS]->() RETURN count(r) AS total", Map.of()
        ).get("total").asLong();

        return new GraphStats(users, follows);
    }
}
