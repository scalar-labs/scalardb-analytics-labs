/*
 * Copyright Scalar, Inc.
 * SPDX-License-Identifier: Apache-2.0
 */
/**
 * The local workspace profile's HTTP transport and the Web UI it serves. Every catalog read and
 * operation runs the same CLI command in process and returns its envelope, so the Web UI observes
 * the same operations, states, and errors as the CLI.
 */
@NullMarked
package com.scalar.db.analytics.labs.application.web;

import org.jspecify.annotations.NullMarked;
