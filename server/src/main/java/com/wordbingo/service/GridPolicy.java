package com.wordbingo.service;

import java.util.*;

public record GridPolicy(int rows, int cols) {
    public static GridPolicy forCount(int count) {
        return switch (count) {
            case 10, 15 -> new GridPolicy(4, 5);
            case 20 -> new GridPolicy(5, 6);
            case 25, 30 -> new GridPolicy(6, 6);
            default -> throw new IllegalArgumentException("Unsupported question count");
        };
    }
    public int size() { return rows * cols; }

    public List<Set<Integer>> lines() {
        var lines = new ArrayList<Set<Integer>>();
        for (int row = 0; row < rows; row++) {
            Set<Integer> line = new HashSet<>();
            for (int col = 0; col < cols; col++) line.add(row * cols + col);
            lines.add(line);
        }
        for (int col = 0; col < cols; col++) {
            Set<Integer> line = new HashSet<>();
            for (int row = 0; row < rows; row++) line.add(row * cols + col);
            lines.add(line);
        }
        if (rows == cols) {
            Set<Integer> a = new HashSet<>(), b = new HashSet<>();
            for (int i = 0; i < rows; i++) {
                a.add(i * cols + i);
                b.add(i * cols + cols - i - 1);
            }
            lines.add(a);
            lines.add(b);
        }
        return lines;
    }

    public List<List<String>> build(LlmService.WordBank bank, Random rng) {
        var answers = new ArrayList<>(bank.questions().stream().map(LlmService.Question::answer).toList());
        Collections.shuffle(answers, rng);
        var lines = lines();
        var guaranteed = lines.get(rng.nextInt(lines.size()));
        var rest = new ArrayList<>(answers.subList(guaranteed.size(), answers.size()));
        rest.addAll(bank.distractors());
        Collections.shuffle(rest, rng);
        var grid = new ArrayList<List<String>>();
        var first = answers.iterator();
        var others = rest.iterator();
        for (int r = 0; r < rows; r++) {
            var row = new ArrayList<String>();
            for (int c = 0; c < cols; c++)
                row.add(guaranteed.contains(r * cols + c) ? first.next() : others.next());
            grid.add(row);
        }
        return grid;
    }
}
