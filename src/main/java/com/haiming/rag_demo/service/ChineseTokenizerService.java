package com.haiming.rag_demo.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

@Service
public class ChineseTokenizerService {

    private static final Logger log = LoggerFactory.getLogger(ChineseTokenizerService.class);

    private final String mode;
    private final String command;
    private final String args;

    public ChineseTokenizerService(
            @Value("${app.retrieval.tokenizer.mode:none}") String mode,
            @Value("${app.retrieval.tokenizer.command:scws}") String command,
            @Value("${app.retrieval.tokenizer.args:-i {input} -r 2}") String args
    ) {
        this.mode = mode == null ? "none" : mode.trim().toLowerCase();
        this.command = command == null || command.isBlank() ? "scws" : command.trim();
        this.args = args == null ? "" : args.trim();
    }

    public String tokenize(String text) {
        if (text == null || text.isBlank()) {
            return "";
        }
        if (!"xunsearch".equals(mode)) {
            return normalize(text);
        }
        return tokenizeByProcess(text);
    }

    private String tokenizeByProcess(String text) {
        Path tempInputFile = null;
        String resolvedArgs = args;
        if (args.contains("{input}")) {
            try {
                tempInputFile = Files.createTempFile("rag-tokenizer-", ".txt");
                Files.writeString(tempInputFile, text, StandardCharsets.UTF_8);
            } catch (IOException ex) {
                throw new IllegalStateException("failed to prepare temporary input file for tokenizer", ex);
            }
            resolvedArgs = args.replace("{input}", tempInputFile.toString());
        }

        List<String> cmd = new ArrayList<>();
        cmd.add(command);
        if (!resolvedArgs.isBlank()) {
            cmd.addAll(Arrays.stream(resolvedArgs.split("\\s+"))
                    .filter(arg -> !arg.isBlank())
                    .toList());
        }
        try {
            Process process;
            try {
                process = new ProcessBuilder(cmd).start();
            } catch (IOException ex) {
                throw new IllegalStateException("failed to start xunsearch tokenizer command: " + String.join(" ", cmd), ex);
            }

            if (!args.contains("{input}")) {
                try (var stdin = process.getOutputStream()) {
                    stdin.write(text.getBytes(StandardCharsets.UTF_8));
                } catch (IOException ex) {
                    String details = collectProcessDiagnostics(process, cmd);
                    process.destroyForcibly();
                    throw new IllegalStateException(
                            "failed to write text to xunsearch tokenizer process. " + details +
                                    " If your tokenizer expects file input, set RAG_TOKENIZER_ARGS to use {input}.",
                            ex
                    );
                }
            }

            String stdout;
            String stderr;
            try {
                stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
                stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
            } catch (IOException ex) {
                process.destroyForcibly();
                throw new IllegalStateException("failed to read xunsearch tokenizer output", ex);
            }

            int exitCode;
            try {
                exitCode = process.waitFor();
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                process.destroyForcibly();
                throw new IllegalStateException("interrupted while waiting for xunsearch tokenizer process", ex);
            }

            if (exitCode != 0) {
                throw new IllegalStateException(
                        "xunsearch tokenizer command failed with exitCode=%d command=\"%s\" stderr=%s"
                                .formatted(exitCode, String.join(" ", cmd), stderr)
                );
            }

            String tokenized = normalize(stdout);
            if (tokenized.isBlank()) {
                throw new IllegalStateException("xunsearch tokenizer produced empty output for non-empty input");
            }
            return tokenized;
        } finally {
            if (tempInputFile != null) {
                try {
                    Files.deleteIfExists(tempInputFile);
                } catch (IOException ex) {
                    log.warn("failed to delete tokenizer temporary file: {}", tempInputFile, ex);
                }
            }
        }
    }

    private String normalize(String text) {
        return text.replaceAll("\\s+", " ").trim();
    }

    private String collectProcessDiagnostics(Process process, List<String> cmd) {
        String stdout = "";
        String stderr = "";
        try {
            stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            stderr = "failed to read diagnostics: " + ex.getMessage();
        }
        return "command=\"" + String.join(" ", cmd) + "\" stdout=" + normalize(stdout) + " stderr=" + normalize(stderr);
    }
}
