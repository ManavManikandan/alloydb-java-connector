/*
 * Copyright 2026 Google LLC
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.google.cloud.alloydb;

import com.google.common.collect.ImmutableList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Delivers every connector event to each of its delegates.
 *
 * <p>Delegates are isolated from one another: a delegate that throws is logged and skipped, so a
 * misbehaving export path can neither fail a connection nor stop the other paths from recording.
 * The first failure of each delegate is logged at warn so a broken export path is visible in
 * production; later failures of that delegate are logged at debug to avoid flooding the log.
 */
class CompositeMetricRecorder implements MetricRecorder {

  private static final Logger logger = LoggerFactory.getLogger(CompositeMetricRecorder.class);

  private final ImmutableList<MetricRecorder> delegates;
  private final boolean enabled;
  // Keyed by identity, populated only in the constructor, and read-only afterwards.
  private final Map<MetricRecorder, AtomicBoolean> failureReported;

  CompositeMetricRecorder(List<MetricRecorder> delegates) {
    this.delegates = ImmutableList.copyOf(delegates);
    this.failureReported = new IdentityHashMap<>();
    for (MetricRecorder delegate : this.delegates) {
      this.failureReported.put(delegate, new AtomicBoolean());
    }
    boolean anyEnabled = false;
    for (MetricRecorder delegate : this.delegates) {
      anyEnabled |= delegate.isEnabled();
    }
    this.enabled = anyEnabled;
  }

  ImmutableList<MetricRecorder> getDelegates() {
    return delegates;
  }

  @Override
  public boolean isEnabled() {
    return enabled;
  }

  @Override
  public void shutdown() {
    for (MetricRecorder delegate : delegates) {
      try {
        delegate.shutdown();
      } catch (RuntimeException e) {
        logFailure(delegate, "shutdown", e);
      }
    }
  }

  @Override
  public void recordDialCount(TelemetryAttributes attrs) {
    for (MetricRecorder delegate : delegates) {
      try {
        delegate.recordDialCount(attrs);
      } catch (RuntimeException e) {
        logFailure(delegate, "recordDialCount", e);
      }
    }
  }

  @Override
  public void recordDialLatency(double latencyMs) {
    for (MetricRecorder delegate : delegates) {
      try {
        delegate.recordDialLatency(latencyMs);
      } catch (RuntimeException e) {
        logFailure(delegate, "recordDialLatency", e);
      }
    }
  }

  @Override
  public void recordOpenConnection(TelemetryAttributes attrs) {
    for (MetricRecorder delegate : delegates) {
      try {
        delegate.recordOpenConnection(attrs);
      } catch (RuntimeException e) {
        logFailure(delegate, "recordOpenConnection", e);
      }
    }
  }

  @Override
  public void recordClosedConnection(TelemetryAttributes attrs) {
    for (MetricRecorder delegate : delegates) {
      try {
        delegate.recordClosedConnection(attrs);
      } catch (RuntimeException e) {
        logFailure(delegate, "recordClosedConnection", e);
      }
    }
  }

  @Override
  public void recordBytesRx(long count) {
    for (MetricRecorder delegate : delegates) {
      try {
        delegate.recordBytesRx(count);
      } catch (RuntimeException e) {
        logFailure(delegate, "recordBytesRx", e);
      }
    }
  }

  @Override
  public void recordBytesTx(long count) {
    for (MetricRecorder delegate : delegates) {
      try {
        delegate.recordBytesTx(count);
      } catch (RuntimeException e) {
        logFailure(delegate, "recordBytesTx", e);
      }
    }
  }

  @Override
  public void recordRefreshCount(TelemetryAttributes attrs) {
    for (MetricRecorder delegate : delegates) {
      try {
        delegate.recordRefreshCount(attrs);
      } catch (RuntimeException e) {
        logFailure(delegate, "recordRefreshCount", e);
      }
    }
  }

  private void logFailure(MetricRecorder delegate, String operation, RuntimeException e) {
    if (failureReported.get(delegate).compareAndSet(false, true)) {
      logger.warn(
          String.format(
              "Metric recorder %s failed during %s. Connections are unaffected; further failures"
                  + " of this recorder are logged at debug.",
              delegate.getClass().getSimpleName(), operation),
          e);
    } else {
      logger.debug(
          String.format(
              "Metric recorder %s failed during %s.",
              delegate.getClass().getSimpleName(), operation),
          e);
    }
  }
}
