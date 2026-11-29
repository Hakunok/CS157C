package com.socialgraph.ui;

import javafx.concurrent.Task;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * A list that loads one page at a time from Neo4j on a background
 * thread, with Previous/Next buttons. Used by All Users (UC-10),
 * Search (UC-11) and Popular Users (UC-12).
 *
 * @param <T> the row type returned by the loader
 */
public final class PagedList<T> extends VBox {

    /** One page of rows plus the total number of rows. */
    public record Page<T>(List<T> items, long total) {}

    /** Loads one page. Runs on a background thread. */
    @FunctionalInterface
    public interface Loader<T> {
        Page<T> load(int pageIndex, int pageSize);
    }

    /** Builds the node for one row. position is 1-based across all pages. */
    @FunctionalInterface
    public interface RowRenderer<T> {
        Node render(T item, long position, Runnable reload);
    }

    private final int pageSize;
    private final String noun;
    private final ExecutorService executor;
    private final Loader<T> loader;
    private final RowRenderer<T> renderer;
    private final Consumer<Throwable> onError;

    private final Label summary = new Label("Loading...");
    private final Label pageLabel = new Label();
    private final ProgressIndicator spinner = new ProgressIndicator();
    private final VBox rows = new VBox(10);
    private final Button previous = new Button("Previous");
    private final Button next = new Button("Next");

    // Ignore results from older requests (e.g. fast typing in a search box).
    private final AtomicInteger generation = new AtomicInteger();
    private int pageIndex = 0;

    public PagedList(String noun, int pageSize, ExecutorService executor,
                     Loader<T> loader, RowRenderer<T> renderer,
                     Consumer<Throwable> onError) {
        super(12);
        this.noun = noun;
        this.pageSize = pageSize;
        this.executor = executor;
        this.loader = loader;
        this.renderer = renderer;
        this.onError = onError;

        summary.getStyleClass().add("muted-label");
        pageLabel.getStyleClass().add("muted-label");
        spinner.setPrefSize(22, 22);
        previous.getStyleClass().add("secondary-button");
        next.getStyleClass().add("primary-button");

        previous.setOnAction(e -> showPage(pageIndex - 1));
        next.setOnAction(e -> showPage(pageIndex + 1));

        HBox status = new HBox(12, summary, spinner);
        status.setAlignment(Pos.CENTER_LEFT);

        HBox pager = new HBox(15, previous, pageLabel, next);
        pager.setAlignment(Pos.CENTER_LEFT);

        getChildren().addAll(status, rows, pager);
    }

    /** Reloads the current page, e.g. after a follow or unfollow. */
    public void reload() {
        showPage(pageIndex);
    }

    /** Goes back to page 1, e.g. after the search text changes. */
    public void firstPage() {
        showPage(0);
    }

    private void showPage(int requestedPage) {
        int page = Math.max(0, requestedPage);
        int requestId = generation.incrementAndGet();

        spinner.setVisible(true);
        previous.setDisable(true);
        next.setDisable(true);

        Task<Page<T>> task = new Task<>() {
            @Override
            protected Page<T> call() {
                return loader.load(page, pageSize);
            }
        };

        task.setOnSucceeded(e -> {
            if (requestId != generation.get()) {
                return;
            }
            Page<T> data = task.getValue();
            long totalPages = Math.max(1, (data.total() + pageSize - 1) / pageSize);

            // The list may have shrunk (e.g. new search text); clamp and retry.
            if (page >= totalPages) {
                showPage((int) totalPages - 1);
                return;
            }

            pageIndex = page;
            render(data, totalPages);
        });

        task.setOnFailed(e -> {
            if (requestId != generation.get()) {
                return;
            }
            spinner.setVisible(false);
            summary.setText("Could not load " + noun + ".");
            onError.accept(task.getException());
        });

        executor.submit(task);
    }

    private void render(Page<T> data, long totalPages) {
        spinner.setVisible(false);
        summary.setText(String.format("%,d %s", data.total(), noun));
        pageLabel.setText(String.format("Page %,d of %,d", pageIndex + 1, totalPages));
        previous.setDisable(pageIndex == 0);
        next.setDisable(pageIndex + 1 >= totalPages);

        rows.getChildren().clear();
        long firstPosition = (long) pageIndex * pageSize + 1;

        for (int i = 0; i < data.items().size(); i++) {
            rows.getChildren().add(
                renderer.render(data.items().get(i), firstPosition + i, this::reload)
            );
        }

        if (data.items().isEmpty()) {
            Label empty = new Label("No " + noun + " found.");
            empty.getStyleClass().add("muted-label");
            rows.getChildren().add(empty);
        }
    }
}
