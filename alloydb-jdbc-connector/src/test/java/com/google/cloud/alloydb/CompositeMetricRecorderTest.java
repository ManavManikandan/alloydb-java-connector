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

import static com.google.common.truth.Truth.assertThat;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.slf4j.LoggerFactory;

public class CompositeMetricRecorderTest {

  private Logger logger;
  private Level originalLevel;
  private ListAppender<ILoggingEvent> appender;

  @Before
  public void captureLogs() {
    logger = (Logger) LoggerFactory.getLogger(CompositeMetricRecorder.class);
    originalLevel = logger.getLevel();
    logger.setLevel(Level.DEBUG);
    appender = new ListAppender<>();
    appender.start();
    logger.addAppender(appender);
  }

  @After
  public void restoreLogs() {
    logger.detachAppender(appender);
    logger.setLevel(originalLevel);
  }

  private List<Level> levelsLogged() {
    List<Level> levels = new ArrayList<>();
    for (ILoggingEvent event : appender.list) {
      levels.add(event.getLevel());
    }
    return levels;
  }

  private static final List<String> ALL_CALLS =
      Arrays.asList(
          "dialCount success",
          "dialLatency",
          "openConnection",
          "closedConnection",
          "bytesRx 7",
          "bytesTx 9",
          "refreshCount success",
          "shutdown");

  private static void recordEverything(MetricRecorder recorder) {
    recorder.recordDialCount(
        TelemetryAttributes.forDial(false, false, TelemetryAttributes.DIAL_SUCCESS));
    recorder.recordDialLatency(1.5);
    recorder.recordOpenConnection(TelemetryAttributes.forConnection(false));
    recorder.recordClosedConnection(TelemetryAttributes.forConnection(false));
    recorder.recordBytesRx(7);
    recorder.recordBytesTx(9);
    recorder.recordRefreshCount(TelemetryAttributes.REFRESH_AHEAD_SUCCEEDED);
    recorder.shutdown();
  }

  @Test
  public void deliversEveryEventToEveryDelegate() {
    FakeMetricRecorder first = new FakeMetricRecorder();
    FakeMetricRecorder second = new FakeMetricRecorder();

    recordEverything(new CompositeMetricRecorder(Arrays.asList(first, second)));

    assertThat(first.getCalls()).containsExactlyElementsIn(ALL_CALLS).inOrder();
    assertThat(second.getCalls()).containsExactlyElementsIn(ALL_CALLS).inOrder();
  }

  @Test
  public void throwingDelegateDoesNotStopTheOthers() {
    FakeMetricRecorder throwing = new FakeMetricRecorder(true, true);
    FakeMetricRecorder healthy = new FakeMetricRecorder();

    // Nothing may escape the composite, including from shutdown.
    recordEverything(new CompositeMetricRecorder(Arrays.asList(throwing, healthy)));

    assertThat(throwing.getCalls()).containsExactlyElementsIn(ALL_CALLS).inOrder();
    assertThat(healthy.getCalls()).containsExactlyElementsIn(ALL_CALLS).inOrder();
  }

  @Test
  public void isEnabledWhenAnyDelegateIsEnabled() {
    MetricRecorder recorder =
        new CompositeMetricRecorder(
            Arrays.asList(new NullMetricRecorder(), new FakeMetricRecorder()));

    assertThat(recorder.isEnabled()).isTrue();
  }

  @Test
  public void isDisabledWhenEveryDelegateIsDisabled() {
    MetricRecorder recorder =
        new CompositeMetricRecorder(
            Arrays.asList(new NullMetricRecorder(), new FakeMetricRecorder(false, false)));

    assertThat(recorder.isEnabled()).isFalse();
  }

  @Test
  public void firstFailurePerDelegateIsWarnAndLaterOnesAreDebug() {
    FakeMetricRecorder first = new FakeMetricRecorder(true, true);
    FakeMetricRecorder second = new FakeMetricRecorder(true, true);
    MetricRecorder recorder = new CompositeMetricRecorder(Arrays.asList(first, second));

    recorder.recordBytesRx(1);
    recorder.recordBytesRx(2);
    recorder.recordBytesTx(3);

    // One warning per delegate on its first failure, then debug for every later failure.
    assertThat(levelsLogged())
        .containsExactly(
            Level.WARN, Level.WARN, Level.DEBUG, Level.DEBUG, Level.DEBUG, Level.DEBUG)
        .inOrder();
  }

  @Test
  public void healthyDelegatesLogNothing() {
    recordEverything(
        new CompositeMetricRecorder(
            Arrays.asList(new FakeMetricRecorder(), new FakeMetricRecorder())));

    assertThat(appender.list).isEmpty();
  }
}
