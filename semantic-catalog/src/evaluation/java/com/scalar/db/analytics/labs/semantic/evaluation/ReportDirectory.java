/*
 * Copyright Scalar, Inc.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.scalar.db.analytics.labs.semantic.evaluation;

import com.fasterxml.jackson.databind.json.JsonMapper;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/**
 * Where reports are kept: {@code <evaluation>/<start time>/} for each run, and an index of them
 * all. Runs are kept across builds, so that later runs can be compared with earlier ones.
 */
final class ReportDirectory {
  static final String INDEX_FILE = "index.html";

  private static final JsonMapper MAPPER = JsonMapper.builder().build();

  private final Path root;
  private final PrintStream warnings;

  ReportDirectory(Path root, PrintStream warnings) {
    this.root = root;
    this.warnings = warnings;
  }

  /** Writes the index again from every report kept, and returns where it is. */
  Path writeIndex() throws IOException {
    Files.createDirectories(root);
    var index = root.resolve(INDEX_FILE);
    Files.writeString(index, HtmlPages.index(kept()));
    return index;
  }

  /** The reports this version can read; any other is left out of the index with a warning. */
  private List<HtmlPages.KeptRun> kept() throws IOException {
    var runs = new ArrayList<HtmlPages.KeptRun>();
    try (Stream<Path> files = Files.find(root, 3, (path, attributes) -> isReport(path))) {
      for (var file : files.sorted().toList()) {
        var directory = root.relativize(file.getParent());
        try {
          var report = MAPPER.readTree(file.toFile());
          if (Report.isReadable(report)) {
            runs.add(new HtmlPages.KeptRun(slashed(directory), report));
          } else {
            warnings.println("Not in the index, written in another format: " + file);
          }
        } catch (IOException e) {
          warnings.println("Not in the index, unreadable: " + file + ": " + e.getMessage());
        }
      }
    }
    return runs;
  }

  private static boolean isReport(Path path) {
    return path.getFileName().toString().equals(Report.JSON_FILE)
        && path.getParent() != null
        && path.getParent().getParent() != null;
  }

  private static String slashed(Path relative) {
    var names = new ArrayList<String>();
    relative.forEach(name -> names.add(name.toString()));
    return String.join("/", names);
  }
}
