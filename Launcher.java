package org.tecsolution.service;

import javafx.application.Application;

/**
 * Обычный (не наследующий Application) класс-запускатель: нужен, чтобы fat JAR
 * (java -jar target/tecsolution-1.0.jar) стартовал без ошибки «JavaFX runtime components are missing».
 * Для разработки используйте: mvn javafx:run.
 */
public final class Launcher {
    private Launcher() {
    }

    public static void main(String[] args) {
        Application.launch(TecSolutionApp.class, args);
    }
}
