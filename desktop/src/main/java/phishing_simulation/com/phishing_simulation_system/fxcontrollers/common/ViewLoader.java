package phishing_simulation.com.phishing_simulation_system.fxcontrollers.common;

import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.layout.StackPane;
import javafx.util.Callback;

import java.io.IOException;
import java.util.Objects;
import java.util.function.Supplier;

public final class ViewLoader {
    private ViewLoader() {
    }

    public static void show(StackPane contentPane, String resourcePath) throws IOException {
        loadInto(contentPane, resourcePath, null);
    }

    public static <T> void show(StackPane contentPane, String resourcePath,
                                Class<T> controllerType, Supplier<? extends T> controllerSupplier) throws IOException {
        Objects.requireNonNull(controllerType, "Controller type is required");
        Objects.requireNonNull(controllerSupplier, "Controller supplier is required");
        loadInto(contentPane, resourcePath, type -> {
            if (type != controllerType) {
                throw new IllegalArgumentException("Unexpected controller: " + type.getName());
            }
            return controllerSupplier.get();
        });
    }

    private static void loadInto(StackPane contentPane, String resourcePath,
                                 Callback<Class<?>, Object> controllerFactory) throws IOException {
        Objects.requireNonNull(contentPane, "Content pane is required");
        var resource = ViewLoader.class.getResource(resourcePath);
        if (resource == null) throw new IOException("FXML resource not found: " + resourcePath);
        FXMLLoader loader = new FXMLLoader(resource);
        if (controllerFactory != null) {
            loader.setControllerFactory(controllerFactory);
        }
        Parent view = loader.load();
        contentPane.getChildren().setAll(view);
    }
}
