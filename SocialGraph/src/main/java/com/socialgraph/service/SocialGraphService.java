package com.socialgraph.service;

import com.socialgraph.model.User;

import java.util.List;

/**
 * Social graph operations used by the JavaFX interface.
 *
 * Graph model: (:User)-[:FOLLOWS]->(:User), where the arrow points
 * from the follower to the user being followed.
 *
 * Paged lists live in their own services:
 * UC-10 and UC-11 in {@link UserSearchService},
 * UC-12 in {@link PopularUsersService}.
 */
public interface SocialGraphService {

    /** Maximum path length for UC-13. */
    int MAX_SEPARATION_HOPS = 4;

    /** A recommended user and how many two-hop paths lead to them. */
    record Recommendation(User user, long pathCount) {}

    /** Follower and following totals for one user. */
    record FollowCounts(long followers, long following) {}

    /** Size of the whole graph, shown on the dashboard. */
    record GraphStats(long users, long follows) {}

    boolean userExists(String username);

    // UC-5: create (source)-[:FOLLOWS]->(target).
    // Rejects self-follows and duplicate follows.
    void follow(String sourceUsername, String targetUsername);

    // UC-6: remove (source)-[:FOLLOWS]->(target).
    void unfollow(String sourceUsername, String targetUsername);

    boolean isFollowing(String sourceUsername, String targetUsername);

    // UC-7: users that this user follows.
    List<User> getFollowing(String username);

    // UC-7: users that follow this user.
    List<User> getFollowers(String username);

    FollowCounts getFollowCounts(String username);

    // UC-8: users followed by both users.
    List<User> getMutualConnections(String firstUsername, String secondUsername);

    // UC-9: users exactly two FOLLOWS hops away, excluding the user
    // and anyone they already follow, each listed once.
    List<Recommendation> getRecommendations(String username, int limit);

    // UC-13: shortest directed FOLLOWS path, at most MAX_SEPARATION_HOPS.
    // Returns the users on the path, or an empty list when none exists.
    List<User> findShortestPath(String sourceUsername, String targetUsername);

    GraphStats getGraphStats();
}
