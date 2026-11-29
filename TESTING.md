# End-to-End Test Script (and screenshot checklist)

This script walks through all 13 use cases in order, through the app only (no Neo4j Browser), and produces every screenshot the report needs. It takes about 20 minutes.

Each page header shows its UC number (blue tag), so screenshots are labelled automatically. Still name each file `UC-XX-short-name.png`.

## 0. Before you start

1. Neo4j is running and loaded (`database/README.md`). On the Home page, **User nodes** should be about 81,306 and **FOLLOWS relationships** about 1,768,135. Screenshot this page: `00-home-graph-size.png`, for report section C(b).
2. Start the app:
   ```bash
   export NEO4J_PASSWORD='your-password'
   cd SocialGraph
   mvn clean javafx:run
   ```
3. To repeat the test later from a clean state, remove only the users the app created. This leaves the dataset untouched. Run in Neo4j Browser:
   ```cypher
   MATCH (u:User {source: 'app'}) DETACH DELETE u;
   ```

## 1. Demo accounts and follow graph

Register these six users (password `password123` for all of them):

| Username | Name | Bio |
|---|---|---|
| alice | Alice Kim | Student at SJSU. Into graphs. |
| bob | Bob Lee | Coffee and chess. |
| carol | Carol Diaz | (any) |
| dave | Dave Patel | *(leave empty, which shows that bio is optional)* |
| erin | Erin Wong | (any) |
| frank | Frank Novak | (any) |

Then create these follows by logging in as each user. The quickest way is **Following & Followers → "Follow by username"**.

```
alice -> bob, erin
bob   -> carol, dave
erin  -> carol, dave
carol -> dave
dave  -> frank
```

What this small graph demonstrates:

- **UC-9.** Alice's recommendations are carol and dave, each shown once, each reached through 2 paths. frank is 3 hops away and must **not** appear.
- **UC-8.** Mutual connections of bob and erin are carol and dave.
- **UC-13.** alice → frank is 3 hops (alice → bob → dave → frank). frank → alice has no path.

## 2. Use cases

The order below is deliberate. Take the UC-9 and UC-13 screenshots before alice makes the extra UC-5 follows, because new follows change recommendations and paths.

| # | Do this | Expected result | Screenshot |
|---|---|---|---|
| UC-1 | Create account → fill in alice's details | Lands on Home, "Welcome, Alice Kim!" | `UC-01-register-form.png` (form filled, password hidden) and `UC-01-register-success.png` |
| UC-1 (error) | Log out → Create account with username `alice` again | Red message: "Username @alice is already registered." | `UC-01-duplicate.png` |
| UC-2 (error) | Log in as alice with a wrong password | "Invalid username or password." | `UC-02-login-error.png` |
| UC-2 | Log in as alice / password123 | Home page | `UC-02-login-success.png` |
| UC-3 | My Profile | Name, @username, email, bio, and no password | `UC-03-profile.png` |
| UC-4 | Edit Profile → change bio and name → Save | Green message: "Profile updated and saved to Neo4j." with new values. Username field greyed out. | `UC-04-edit-form.png`, `UC-04-edit-saved.png` |
| UC-9 | As alice → Recommendations | carol and dave, each once, "followed by 2 people you follow". frank is absent (3 hops away). | `UC-09-recommendations.png` |
| UC-13 | Degrees of Separation → from `alice` to `frank` | "Degrees of separation: 3", alice → bob → dave → frank | `UC-13-path.png` |
| UC-13 (no path) | From `frank` to `alice` | "No connection found … within 4 hops" | `UC-13-no-path.png` |
| UC-8 | Mutual Connections → first `bob`, second `erin` | "Users followed by both: 2", carol and dave | `UC-08-mutual.png` |
| UC-5 (error: self) | Following & Followers → type `alice` → Follow | "You cannot follow yourself." | `UC-05-error-self.png` |
| UC-5 (error: duplicate) | Type `bob` → Follow | "You already follow @bob." | `UC-05-error-duplicate.png` |
| UC-5 (from UC-9) | Recommendations → Follow **carol** | "You are now following @carol.", and carol leaves the list | `UC-05-follow-recommendation.png` |
| UC-5 (from UC-11) | Search Users → type `maya` → Follow a result | Green "You are now following @user_…" | `UC-05-follow-search.png` |
| UC-5 (from UC-12) | Popular Users → Follow the #1 user | Same green message, and the row shows a Following badge | `UC-05-follow-popular.png` |
| UC-5 (from UC-10) | All Users → Follow any `user_…` row | Same green message | `UC-05-follow-all-users.png` |
| UC-6 | Following & Followers → Unfollow next to one of those dataset users | "You unfollowed @…", and the user leaves the Following list | `UC-06-unfollow.png` |
| UC-7 | Log in as **carol** → Following & Followers | Following: dave. Followers: alice, bob, erin. Two separate lists. | `UC-07-following-followers.png` |
| UC-10 | All Users | Paged list sorted by username, with "You" on your own row and "Following" on followed users. Usernames starting with a–f (alice, bob, …) come before `user_…`, so they are on page 1. | `UC-10-all-users.png` |
| UC-11 | Search Users → type `car`, then `Kim` | Partial, case-insensitive matches on username and name | `UC-11-search.png` |
| UC-12 | Popular Users | #1, #2, … with follower counts in descending order | `UC-12-popular.png` |

## 3. Optional: real dataset accounts

`database/demo_accounts.csv` (shared privately, never committed) has 20 imported Twitter accounts that can log in. Log in as one and open **Recommendations** and **Degrees of Separation** to show the queries working on the full 1.7M-edge graph. These make good extra screenshots for the report.

## 4. Input checks to try (source-code quality points)

- Register with an empty name, an invalid email (`abc`), or a short password (`123`): each shows a clear red message.
- Follow or unfollow with an empty username: "Username is required."
- Mutual or Degrees with an unknown username: "User not found: @…"
- Mutual or Degrees with the same user twice: an explanatory message.
- Stop Neo4j and start the app: "Database connection failed" with a Retry button.
