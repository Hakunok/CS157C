package com.socialgraph;

import com.socialgraph.database.Neo4jConnection;
import com.socialgraph.model.User;
import com.socialgraph.service.Neo4jAuthService;
import com.socialgraph.service.Neo4jSocialGraphService;
import com.socialgraph.service.PopularUsersService;
import com.socialgraph.service.SocialGraphService;
import com.socialgraph.service.SocialGraphService.FollowCounts;
import com.socialgraph.service.SocialGraphService.GraphStats;
import com.socialgraph.service.SocialGraphService.Recommendation;
import com.socialgraph.service.UserSearchService;
import com.socialgraph.ui.PagedList;

import javafx.animation.PauseTransition;
import javafx.application.Application;
import javafx.concurrent.Task;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.PasswordField;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Separator;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.util.Duration;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * SocialGraph JavaFX application.
 *
 * Each sidebar page implements one or more of the 13 use cases and
 * shows its UC number in the page header, so screenshots are labelled.
 * Database work runs on background threads so the window never freezes.
 */
public class Main extends Application {

    private static final int PAGE_SIZE = 20;
    private static final int RECOMMENDATION_LIMIT = 100;

    private Neo4jConnection connection;
    private Neo4jAuthService auth;
    private SocialGraphService social;
    private UserSearchService searchService;
    private PopularUsersService popularService;

    private Stage stage;
    private BorderPane layout;
    private User currentUser;

    private final ExecutorService executor = Executors.newFixedThreadPool(3, runnable -> {
        Thread thread = new Thread(runnable, "neo4j-worker");
        thread.setDaemon(true);
        return thread;
    });

    // =================================================================
    // Start-up and shutdown
    // =================================================================

    @Override
    public void start(Stage primaryStage) {
        stage = primaryStage;
        stage.setTitle("SocialGraph");
        stage.setMinWidth(980);
        stage.setMinHeight(680);
        connectToDatabase();
        stage.show();
    }

    private void connectToDatabase() {
        try {
            if (connection != null) {
                connection.close();
            }
            connection = new Neo4jConnection();
            auth = new Neo4jAuthService(connection.getDriver());
            social = new Neo4jSocialGraphService(connection.getDriver());
            searchService = new UserSearchService(connection.getDriver());
            popularService = new PopularUsersService(connection.getDriver());
            showWelcome();
        } catch (Exception ex) {
            connection = null;
            showStartupError(ex.getMessage());
        }
    }

    @Override
    public void stop() {
        executor.shutdownNow();
        if (connection != null) {
            connection.close();
        }
    }

    // =================================================================
    // Small UI helpers
    // =================================================================

    private Label heading(String text) {
        Label label = new Label(text);
        label.setWrapText(true);
        label.getStyleClass().add("page-title");
        return label;
    }

    private Label sectionTitle(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("section-title");
        return label;
    }

    private Label muted(String text) {
        Label label = new Label(text);
        label.setWrapText(true);
        label.getStyleClass().add("muted-label");
        return label;
    }

    private Label badge(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("badge");
        return label;
    }

    private TextField field(String prompt) {
        TextField field = new TextField();
        field.setPromptText(prompt);
        field.setPrefHeight(40);
        return field;
    }

    private Button button(String text, boolean primary) {
        Button button = new Button(text);
        button.setPrefHeight(38);
        button.setMinWidth(110);
        button.getStyleClass().add(primary ? "primary-button" : "secondary-button");
        return button;
    }

    private VBox card(Node... children) {
        VBox box = new VBox(12, children);
        box.getStyleClass().add("card");
        return box;
    }

    /** Page with a title, a "UC-x" tag and a one-line description. */
    private VBox page(String title, String useCase, String description) {
        Label tag = new Label(useCase);
        tag.getStyleClass().add("uc-tag");

        HBox header = new HBox(14, heading(title), tag);
        header.setAlignment(Pos.CENTER_LEFT);

        VBox box = new VBox(18, header, muted(description));
        box.setPadding(new Insets(32));
        return box;
    }

    /** Label for inline success and error messages. Empty until used. */
    private Label statusLabel() {
        Label label = new Label();
        label.setWrapText(true);
        label.setManaged(false);
        label.setVisible(false);
        return label;
    }

    private void showStatus(Label label, String message, boolean success) {
        label.setText(message);
        label.getStyleClass().removeAll("error-label", "success-label");
        label.getStyleClass().add(success ? "success-label" : "error-label");
        label.setManaged(true);
        label.setVisible(true);
    }

    /** Shows our own validation messages as-is and database failures with a prefix. */
    private static String describe(Throwable error) {
        Throwable cause = error;
        while (cause != null) {
            if (cause instanceof IllegalArgumentException) {
                return cause.getMessage();
            }
            cause = cause.getCause();
        }
        return "Database error: " + (error == null ? "unknown" : error.getMessage());
    }

    /** Runs Neo4j work off the UI thread, then updates the UI. */
    private <T> void runInBackground(Supplier<T> work, Consumer<T> onSuccess,
                                     Consumer<String> onError) {
        Task<T> task = new Task<>() {
            @Override
            protected T call() {
                return work.get();
            }
        };
        task.setOnSucceeded(e -> onSuccess.accept(task.getValue()));
        task.setOnFailed(e -> onError.accept(describe(task.getException())));
        executor.submit(task);
    }

    private void setContent(VBox content) {
        ScrollPane scroll = new ScrollPane(content);
        scroll.setFitToWidth(true);
        layout.setCenter(scroll);
    }

    private void showScene(Region root, double width, double height) {
        Scene scene = new Scene(root, width, height);
        var css = getClass().getResource("/css/styles.css");
        if (css != null) {
            scene.getStylesheets().add(css.toExternalForm());
        }
        stage.setScene(scene);
    }

    // =================================================================
    // Welcome, UC-2 Log in, UC-1 Register
    // =================================================================

    private void authScreen(VBox form) {
        form.setMaxWidth(440);
        form.setAlignment(Pos.CENTER_LEFT);

        StackPane root = new StackPane(form);
        root.setPadding(new Insets(30));

        ScrollPane scroll = new ScrollPane(root);
        scroll.setFitToWidth(true);
        scroll.setFitToHeight(true);
        showScene(scroll, 1100, 720);
    }

    private VBox authCard(String title, String useCase) {
        VBox box = card();
        box.setSpacing(14);
        if (useCase == null) {
            box.getChildren().add(heading(title));
        } else {
            Label tag = new Label(useCase);
            tag.getStyleClass().add("uc-tag");
            HBox header = new HBox(12, heading(title), tag);
            header.setAlignment(Pos.CENTER_LEFT);
            box.getChildren().add(header);
        }
        return box;
    }

    private void showStartupError(String message) {
        VBox box = authCard("Database connection failed", null);
        Button retry = button("Retry connection", true);
        retry.setOnAction(e -> connectToDatabase());
        box.getChildren().addAll(
            muted(message == null ? "Unknown error." : message),
            muted("Check that Neo4j is running and NEO4J_PASSWORD is set."),
            retry
        );
        authScreen(box);
    }

    private void showWelcome() {
        VBox box = authCard("SocialGraph", null);
        Button login = button("Log in", true);
        Button register = button("Create account", false);
        login.setMaxWidth(Double.MAX_VALUE);
        register.setMaxWidth(Double.MAX_VALUE);
        login.setOnAction(e -> showLogin());
        register.setOnAction(e -> showRegister());

        box.getChildren().addAll(
            muted("A social network on a Neo4j graph: follow people, "
                + "get recommendations and explore connections."),
            login, register
        );
        authScreen(box);
    }

    private void showLogin() {
        VBox box = authCard("Log in", "UC-2");

        TextField username = field("Username");
        PasswordField password = new PasswordField();
        password.setPromptText("Password");
        password.setPrefHeight(40);

        Label status = statusLabel();
        Button login = button("Log in", true);
        Button back = button("Back", false);

        login.setOnAction(e -> {
            login.setDisable(true);
            String name = username.getText();
            String secret = password.getText();
            runInBackground(
                () -> auth.login(name, secret),
                user -> {
                    currentUser = user;
                    showDashboard();
                },
                error -> {
                    login.setDisable(false);
                    showStatus(status, error, false);
                }
            );
        });
        password.setOnAction(e -> login.fire());
        back.setOnAction(e -> showWelcome());

        box.getChildren().addAll(
            new Label("Username"), username,
            new Label("Password"), password,
            status, new HBox(10, login, back)
        );
        authScreen(box);
    }

    private void showRegister() {
        VBox box = authCard("Create account", "UC-1");

        TextField name = field("Full name (required)");
        TextField username = field("Username (required, saved in lowercase)");
        TextField email = field("Email (required)");
        PasswordField password = new PasswordField();
        password.setPromptText("Password (required, at least 8 characters)");
        password.setPrefHeight(40);
        PasswordField confirm = new PasswordField();
        confirm.setPromptText("Confirm password");
        confirm.setPrefHeight(40);
        TextArea bio = new TextArea();
        bio.setPromptText("Bio (optional)");
        bio.setPrefRowCount(2);
        bio.setWrapText(true);

        Label status = statusLabel();
        Button create = button("Create account", true);
        Button back = button("Back", false);

        create.setOnAction(e -> {
            if (!password.getText().equals(confirm.getText())) {
                showStatus(status, "Passwords do not match.", false);
                return;
            }
            create.setDisable(true);
            String n = name.getText(), u = username.getText(), m = email.getText();
            String p = password.getText(), b = bio.getText();
            runInBackground(
                () -> auth.register(n, u, m, p, b),
                user -> {
                    currentUser = user;
                    showDashboard();
                },
                error -> {
                    create.setDisable(false);
                    showStatus(status, error, false);
                }
            );
        });
        back.setOnAction(e -> showWelcome());

        box.getChildren().addAll(
            name, username, email, password, confirm, bio,
            status, new HBox(10, create, back)
        );
        authScreen(box);
    }

    // =================================================================
    // Main window with sidebar
    // =================================================================

    private Button nav(String text, Runnable action) {
        Button button = new Button(text);
        button.setMaxWidth(Double.MAX_VALUE);
        button.setAlignment(Pos.CENTER_LEFT);
        button.setPrefHeight(38);
        button.getStyleClass().add("sidebar-button");
        button.setOnAction(e -> action.run());
        return button;
    }

    private Label navGroup(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("sidebar-group");
        return label;
    }

    private void showDashboard() {
        layout = new BorderPane();

        Label logo = new Label("SocialGraph");
        logo.getStyleClass().add("sidebar-logo");
        Label account = new Label("@" + currentUser.getUsername());

        Region spacer = new Region();
        VBox.setVgrow(spacer, Priority.ALWAYS);

        VBox sidebar = new VBox(4,
            logo, account, new Separator(),
            nav("Home", this::showHome),
            navGroup("ACCOUNT"),
            nav("My Profile", () -> showProfile(null)),
            nav("Edit Profile", this::showEditProfile),
            navGroup("DISCOVER"),
            nav("All Users", this::showAllUsers),
            nav("Search Users", this::showSearch),
            nav("Popular Users", this::showPopularUsers),
            nav("Recommendations", this::showRecommendations),
            navGroup("MY NETWORK"),
            nav("Following & Followers", this::showConnections),
            nav("Mutual Connections", this::showMutualConnections),
            nav("Degrees of Separation", this::showDegrees),
            spacer,
            nav("Log out", () -> {
                currentUser = null;
                showWelcome();
            })
        );
        sidebar.setPadding(new Insets(22, 14, 22, 14));
        sidebar.setPrefWidth(230);
        sidebar.getStyleClass().add("sidebar");

        layout.setLeft(sidebar);
        showScene(layout, 1180, 760);
        showHome();
    }

    // =================================================================
    // Home: account summary and graph size
    // =================================================================

    private VBox statCard(String title, Label value, String caption) {
        value.getStyleClass().add("stat-number");
        VBox box = card(muted(title), value, muted(caption));
        HBox.setHgrow(box, Priority.ALWAYS);
        box.setMaxWidth(Double.MAX_VALUE);
        return box;
    }

    private void showHome() {
        VBox content = page("Welcome, " + currentUser.getName() + "!", "Home",
            "You are logged in as @" + currentUser.getUsername() + ".");

        Label followers = new Label("...");
        Label following = new Label("...");
        Label users = new Label("...");
        Label follows = new Label("...");
        Label status = statusLabel();

        HBox mine = new HBox(16,
            statCard("Followers", followers, "people who follow you"),
            statCard("Following", following, "people you follow"));
        HBox graph = new HBox(16,
            statCard("User nodes", users, ":User nodes in Neo4j"),
            statCard("FOLLOWS relationships", follows, "directed follow edges"));

        content.getChildren().addAll(
            sectionTitle("Your network"), mine,
            sectionTitle("Graph database"), graph, status
        );
        setContent(content);

        String me = currentUser.getUsername();
        runInBackground(() -> social.getFollowCounts(me), counts -> {
            followers.setText(String.format("%,d", counts.followers()));
            following.setText(String.format("%,d", counts.following()));
        }, error -> showStatus(status, error, false));

        runInBackground(social::getGraphStats, (GraphStats stats) -> {
            users.setText(String.format("%,d", stats.users()));
            follows.setText(String.format("%,d", stats.follows()));
        }, error -> showStatus(status, error, false));
    }

    // =================================================================
    // UC-3 View profile, UC-4 Edit profile
    // =================================================================

    private HBox detail(String label, String value) {
        Label key = new Label(label);
        key.getStyleClass().add("detail-key");
        key.setMinWidth(90);
        Label val = new Label(value);
        val.setWrapText(true);
        return new HBox(12, key, val);
    }

    private void showProfile(String flashMessage) {
        VBox content = page("My Profile", "UC-3", "Your profile as stored in Neo4j.");
        Label status = statusLabel();
        if (flashMessage != null) {
            showStatus(status, flashMessage, true);
        }
        content.getChildren().add(status);
        setContent(content);

        String me = currentUser.getUsername();
        runInBackground(() -> auth.findUser(me), user -> {
            if (user == null) {
                showStatus(status, "Your account could not be found.", false);
                return;
            }
            currentUser = user;

            Label counts = muted("Loading follower counts...");
            Button edit = button("Edit profile", true);
            edit.setOnAction(e -> showEditProfile());

            content.getChildren().add(card(
                heading(user.getName()),
                muted("@" + user.getUsername()),
                new Separator(),
                detail("Name", user.getName()),
                detail("Username", "@" + user.getUsername()),
                detail("Email", user.getEmail()),
                detail("Bio", user.getBio().isBlank() ? "(no bio provided)" : user.getBio()),
                counts,
                edit
            ));

            runInBackground(() -> social.getFollowCounts(me),
                (FollowCounts c) -> counts.setText(String.format(
                    "%,d followers · %,d following", c.followers(), c.following())),
                error -> counts.setText(error));
        }, error -> showStatus(status, error, false));
    }

    private void showEditProfile() {
        VBox content = page("Edit Profile", "UC-4",
            "Update your name, email and bio. Your username cannot be changed.");

        TextField username = field("Username");
        username.setText("@" + currentUser.getUsername());
        username.setDisable(true);

        TextField name = field("Full name");
        name.setText(currentUser.getName());
        TextField email = field("Email");
        email.setText(currentUser.getEmail());
        TextArea bio = new TextArea(currentUser.getBio());
        bio.setPromptText("Bio (optional)");
        bio.setPrefRowCount(3);
        bio.setWrapText(true);

        Label status = statusLabel();
        Button save = button("Save changes", true);
        Button cancel = button("Cancel", false);

        save.setOnAction(e -> {
            save.setDisable(true);
            String me = currentUser.getUsername();
            String n = name.getText(), m = email.getText(), b = bio.getText();
            runInBackground(
                () -> auth.updateProfile(me, n, m, b),
                user -> {
                    currentUser = user;
                    showProfile("Profile updated and saved to Neo4j.");
                },
                error -> {
                    save.setDisable(false);
                    showStatus(status, error, false);
                }
            );
        });
        cancel.setOnAction(e -> showProfile(null));

        content.getChildren().add(card(
            new Label("Username (read-only)"), username,
            new Label("Full name"), name,
            new Label("Email"), email,
            new Label("Bio"), bio,
            status, new HBox(10, save, cancel)
        ));
        setContent(content);
    }

    // =================================================================
    // Shared user rows and follow buttons (UC-5 / UC-6)
    // =================================================================

    /** A row with name and @username, followed by any extra nodes. */
    private HBox userRow(User user, Node... trailing) {
        Label name = new Label(user.getName());
        name.getStyleClass().add("user-name");
        VBox info = new VBox(2, name, muted("@" + user.getUsername()));

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        HBox row = new HBox(12, info, spacer);
        row.getChildren().addAll(trailing);
        row.setAlignment(Pos.CENTER_LEFT);
        row.getStyleClass().add("user-row");
        return row;
    }

    private boolean isMe(User user) {
        return user.getUsername().equalsIgnoreCase(currentUser.getUsername());
    }

    /**
     * Follow (UC-5) or Unfollow (UC-6) button for one user.
     * Reports the result in the status label, then runs afterChange.
     */
    private Button followButton(User user, boolean following, Label status, Runnable afterChange) {
        Button button = button(following ? "Unfollow" : "Follow", !following);
        button.setOnAction(e -> {
            button.setDisable(true);
            String me = currentUser.getUsername();
            String them = user.getUsername();
            runInBackground(() -> {
                if (following) {
                    social.unfollow(me, them);
                } else {
                    social.follow(me, them);
                }
                return null;
            }, ignored -> {
                showStatus(status, following
                    ? "You unfollowed @" + them + "."
                    : "You are now following @" + them + ".", true);
                afterChange.run();
            }, error -> {
                button.setDisable(false);
                showStatus(status, error, false);
            });
        });
        return button;
    }

    /** "You" badge for yourself, otherwise a Following badge and/or button. */
    private Node[] followControls(User user, boolean following, Label status, Runnable afterChange) {
        if (isMe(user)) {
            return new Node[] {badge("You")};
        }
        Button action = followButton(user, following, status, afterChange);
        return following
            ? new Node[] {badge("Following"), action}
            : new Node[] {action};
    }

    /** Scrollable list for long results (some dataset users have thousands). */
    private ListView<User> userListView(List<User> users, Function<User, Node[]> trailing) {
        ListView<User> list = new ListView<>();
        list.getItems().setAll(users);
        list.setPrefHeight(Math.min(440, Math.max(70, users.size() * 66 + 6)));
        list.getStyleClass().add("user-list");
        list.setCellFactory(view -> new ListCell<>() {
            @Override
            protected void updateItem(User user, boolean empty) {
                super.updateItem(user, empty);
                setText(null);
                setGraphic(empty || user == null ? null : userRow(user, trailing.apply(user)));
            }
        });
        return list;
    }

    // =================================================================
    // UC-10 View all users, UC-11 Search users
    // =================================================================

    private PagedList<UserSearchService.UserSearchResult> userSearchList(
            Supplier<String> searchText, String noun, Label status) {

        String me = currentUser.getUsername();
        return new PagedList<>(noun, PAGE_SIZE, executor,
            (page, size) -> {
                String text = searchText.get();
                if (text == null) {
                    return new PagedList.Page<>(List.of(), 0);
                }
                return new PagedList.Page<>(
                    searchService.searchWithFollowStatus(me, text, page, size),
                    searchService.countUsers(text));
            },
            (item, position, reload) -> userRow(item.user(),
                followControls(item.user(), item.following(), status, reload)),
            error -> showStatus(status, describe(error), false));
    }

    private void showAllUsers() {
        VBox content = page("All Users", "UC-10",
            "Every user in the graph, sorted by username, including you and people you "
                + "already follow. Use Follow / Unfollow on any row (UC-5 / UC-6).");
        Label status = statusLabel();
        PagedList<UserSearchService.UserSearchResult> list =
            userSearchList(() -> "", "users", status);

        content.getChildren().addAll(status, list);
        setContent(content);
        list.firstPage();
    }

    private void showSearch() {
        VBox content = page("Search Users", "UC-11",
            "Type part of a name or username. Matching is case-insensitive and partial.");
        TextField search = field("Search by name or username, e.g. \"maya\" or \"user_12\"");
        Label status = statusLabel();

        // A blank box shows nothing; null tells the loader to skip the query.
        PagedList<UserSearchService.UserSearchResult> list = userSearchList(
            () -> search.getText().isBlank() ? null : search.getText(),
            "matching users", status);

        // Wait until typing pauses before querying Neo4j.
        PauseTransition pause = new PauseTransition(Duration.millis(300));
        pause.setOnFinished(e -> list.firstPage());
        search.textProperty().addListener((obs, old, value) -> pause.playFromStart());
        search.setOnAction(e -> list.firstPage());

        content.getChildren().addAll(search, status, list);
        setContent(content);
        list.firstPage();
        search.requestFocus();
    }

    // =================================================================
    // UC-12 Popular users
    // =================================================================

    private void showPopularUsers() {
        VBox content = page("Popular Users", "UC-12",
            "Users ranked by number of followers, most-followed first.");
        Label status = statusLabel();
        String me = currentUser.getUsername();

        PagedList<PopularUsersService.PopularUser> list = new PagedList<>(
            "ranked users", PAGE_SIZE, executor,
            (page, size) -> new PagedList.Page<>(
                popularService.getPopularUsers(me, page, size),
                popularService.countUsers()),
            (item, position, reload) -> {
                Label rank = new Label("#" + position);
                rank.getStyleClass().add("rank-label");
                rank.setMinWidth(56);
                Label followers = badge(String.format("%,d followers", item.followers()));

                Node[] controls = followControls(item.user(), item.following(), status, reload);
                Node[] trailing = new Node[controls.length + 1];
                trailing[0] = followers;
                System.arraycopy(controls, 0, trailing, 1, controls.length);

                HBox row = userRow(item.user(), trailing);
                row.getChildren().add(0, rank);
                return row;
            },
            error -> showStatus(status, describe(error), false));

        content.getChildren().addAll(status, list);
        setContent(content);
        list.firstPage();
    }

    // =================================================================
    // UC-9 Friend recommendations
    // =================================================================

    private void showRecommendations() {
        VBox content = page("Friend Recommendations", "UC-9",
            "People exactly two hops away: you follow A, and A follows them. "
                + "You and people you already follow are left out, and each person appears once.");
        Label status = statusLabel();
        Label summary = muted("Loading recommendations...");
        VBox results = new VBox(10);
        content.getChildren().addAll(status, summary, results);
        setContent(content);
        loadRecommendations(summary, results, status);
    }

    private void loadRecommendations(Label summary, VBox results, Label status) {
        String me = currentUser.getUsername();
        runInBackground(() -> social.getRecommendations(me, RECOMMENDATION_LIMIT), recs -> {
            results.getChildren().clear();
            if (recs.isEmpty()) {
                summary.setText("No recommendations yet. Follow a few people first "
                    + "(All Users or Popular Users), then come back.");
                return;
            }
            summary.setText(recs.size() == RECOMMENDATION_LIMIT
                ? "Top " + RECOMMENDATION_LIMIT + " recommendations, strongest first."
                : recs.size() + " recommendations, strongest first.");

            for (Recommendation rec : recs) {
                String via = rec.pathCount() == 1
                    ? "followed by 1 person you follow"
                    : String.format("followed by %,d people you follow", rec.pathCount());
                results.getChildren().add(userRow(rec.user(),
                    muted(via),
                    followButton(rec.user(), false, status,
                        () -> loadRecommendations(summary, results, status))));
            }
        }, error -> {
            summary.setText("");
            showStatus(status, error, false);
        });
    }

    // =================================================================
    // UC-7 Following & followers (+ UC-5 / UC-6 by username)
    // =================================================================

    private void showConnections() {
        VBox content = page("Following & Followers", "UC-7",
            "Follows are directed, so the two lists are separate.");
        Label status = statusLabel();

        // Follow or unfollow by typing a username (UC-5 / UC-6).
        TextField target = field("Username, e.g. user_12345");
        HBox.setHgrow(target, Priority.ALWAYS);
        Button follow = button("Follow", true);
        Button unfollow = button("Unfollow", false);
        VBox byName = card(sectionTitle("Follow or unfollow by username"),
            new HBox(10, target, follow, unfollow));

        VBox followingBox = new VBox(10, sectionTitle("Following"), muted("Loading..."));
        VBox followersBox = new VBox(10, sectionTitle("Followers"), muted("Loading..."));
        HBox.setHgrow(followingBox, Priority.ALWAYS);
        HBox.setHgrow(followersBox, Priority.ALWAYS);
        followingBox.setMaxWidth(Double.MAX_VALUE);
        followersBox.setMaxWidth(Double.MAX_VALUE);
        followingBox.setPrefWidth(400);
        followersBox.setPrefWidth(400);
        HBox lists = new HBox(20, followingBox, followersBox);

        Runnable reload = () -> loadConnections(followingBox, followersBox, status);

        follow.setOnAction(e -> changeFollowByName(target.getText(), true, status, reload));
        unfollow.setOnAction(e -> changeFollowByName(target.getText(), false, status, reload));
        target.setOnAction(e -> follow.fire());

        content.getChildren().addAll(byName, status, lists);
        setContent(content);
        reload.run();
    }

    private void changeFollowByName(String username, boolean follow, Label status, Runnable reload) {
        String me = currentUser.getUsername();
        String them = username == null ? "" : username.trim();
        runInBackground(() -> {
            if (follow) {
                social.follow(me, them);
            } else {
                social.unfollow(me, them);
            }
            return null;
        }, ignored -> {
            String clean = them.startsWith("@") ? them.substring(1) : them;
            showStatus(status, follow
                ? "You are now following @" + clean.toLowerCase() + "."
                : "You unfollowed @" + clean.toLowerCase() + ".", true);
            reload.run();
        }, error -> showStatus(status, error, false));
    }

    private void loadConnections(VBox followingBox, VBox followersBox, Label status) {
        String me = currentUser.getUsername();
        Runnable reload = () -> loadConnections(followingBox, followersBox, status);

        runInBackground(() -> social.getFollowing(me), users -> {
            followingBox.getChildren().setAll(
                sectionTitle(String.format("Following (%,d)", users.size())),
                users.isEmpty()
                    ? muted("You are not following anyone yet.")
                    : userListView(users, user -> new Node[] {
                        followButton(user, true, status, reload)})
            );
        }, error -> showStatus(status, error, false));

        runInBackground(() -> social.getFollowers(me), users -> {
            followersBox.getChildren().setAll(
                sectionTitle(String.format("Followers (%,d)", users.size())),
                users.isEmpty()
                    ? muted("No one follows you yet.")
                    : userListView(users, user -> new Node[0])
            );
        }, error -> showStatus(status, error, false));
    }

    // =================================================================
    // UC-8 Mutual connections
    // =================================================================

    private void showMutualConnections() {
        VBox content = page("Mutual Connections", "UC-8",
            "Users followed by both people: (first)-[:FOLLOWS]->(x)<-[:FOLLOWS]-(second).");

        TextField first = field("First username");
        first.setText(currentUser.getUsername());
        TextField second = field("Second username");
        Button find = button("Find mutual connections", true);
        Label status = statusLabel();
        VBox results = new VBox(10);

        find.setOnAction(e -> {
            find.setDisable(true);
            results.getChildren().clear();
            status.setVisible(false);
            status.setManaged(false);
            String a = first.getText(), b = second.getText();
            runInBackground(() -> social.getMutualConnections(a, b), users -> {
                find.setDisable(false);
                results.getChildren().add(sectionTitle(
                    String.format("Users followed by both: %,d", users.size())));
                results.getChildren().add(users.isEmpty()
                    ? muted("These two users do not follow anyone in common.")
                    : userListView(users, user -> new Node[0]));
            }, error -> {
                find.setDisable(false);
                showStatus(status, error, false);
            });
        });
        second.setOnAction(e -> find.fire());

        content.getChildren().addAll(
            card(new Label("First user"), first, new Label("Second user"), second, find),
            status, results);
        setContent(content);
    }

    // =================================================================
    // UC-13 Degrees of separation
    // =================================================================

    private void showDegrees() {
        VBox content = page("Degrees of Separation", "UC-13",
            "Shortest directed follow path from the first user to the second, up to "
                + SocialGraphService.MAX_SEPARATION_HOPS
                + " hops. Tip: find usernames in All Users (UC-10).");

        TextField from = field("From username");
        from.setText(currentUser.getUsername());
        TextField to = field("To username");
        Button find = button("Find shortest path", true);
        Label status = statusLabel();
        VBox results = new VBox(14);

        find.setOnAction(e -> {
            find.setDisable(true);
            results.getChildren().clear();
            status.setVisible(false);
            status.setManaged(false);
            String a = from.getText(), b = to.getText();
            runInBackground(() -> social.findShortestPath(a, b), path -> {
                find.setDisable(false);
                if (path.isEmpty()) {
                    results.getChildren().add(card(
                        sectionTitle("No connection found"),
                        muted("There is no directed follow path from the first user to the "
                            + "second within " + SocialGraphService.MAX_SEPARATION_HOPS + " hops.")));
                    return;
                }
                results.getChildren().add(card(
                    sectionTitle("Degrees of separation: " + (path.size() - 1)),
                    pathView(path)));
            }, error -> {
                find.setDisable(false);
                showStatus(status, error, false);
            });
        });
        to.setOnAction(e -> find.fire());

        content.getChildren().addAll(
            card(new Label("From"), from, new Label("To"), to, find),
            status, results);
        setContent(content);
    }

    /** Draws a path as  [Name @user] → [Name @user] → ... */
    private FlowPane pathView(List<User> path) {
        FlowPane flow = new FlowPane(8, 8);
        for (int i = 0; i < path.size(); i++) {
            if (i > 0) {
                Label arrow = new Label("→");
                arrow.getStyleClass().add("path-arrow");
                flow.getChildren().add(arrow);
            }
            User user = path.get(i);
            Label chip = new Label(user.getName() + "\n@" + user.getUsername());
            chip.getStyleClass().add("path-chip");
            flow.getChildren().add(chip);
        }
        return flow;
    }

    public static void main(String[] args) {
        launch(args);
    }
}
