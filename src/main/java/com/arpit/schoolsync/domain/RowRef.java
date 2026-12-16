package com.arpit.schoolsync.domain;

/** A raw row, identified by the file it came from and its row number in that file. */
public record RowRef(String sourceFile, int sourceRow) {}
