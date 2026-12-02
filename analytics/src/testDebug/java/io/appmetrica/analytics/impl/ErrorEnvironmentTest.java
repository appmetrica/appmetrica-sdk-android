package io.appmetrica.analytics.impl;

import io.appmetrica.analytics.impl.utils.MeasuredJsonMap;
import io.appmetrica.analytics.impl.utils.limitation.SimpleMapLimitation;
import io.appmetrica.gradle.testutils.CommonTest;
import org.json.JSONObject;
import org.junit.Before;
import org.junit.Test;
import org.mockito.Mock;
import org.mockito.MockedConstruction;
import org.mockito.MockitoAnnotations;

import static io.appmetrica.analytics.impl.TestsData.TEST_ENVIRONMENT_KEY;
import static io.appmetrica.analytics.impl.TestsData.TEST_ENVIRONMENT_VALUE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.verify;

public class ErrorEnvironmentTest extends CommonTest {

    @Mock
    private SimpleMapLimitation mSimpleMapLimitation;
    private ErrorEnvironment mErrorEnvironment;

    @Before
    public void setUp() {
        MockitoAnnotations.openMocks(this);
        mErrorEnvironment = new ErrorEnvironment(mSimpleMapLimitation);
    }

    @Test
    public void testPutShouldUseLimitation() {
        mErrorEnvironment.put(TEST_ENVIRONMENT_KEY, TEST_ENVIRONMENT_VALUE);
        verify(mSimpleMapLimitation).tryToAddValue(
            any(MeasuredJsonMap.class), eq(TEST_ENVIRONMENT_KEY), eq(TEST_ENVIRONMENT_VALUE)
        );
    }

    @Test
    public void testClear() {
        doAnswer(invocation -> {
            MeasuredJsonMap map = invocation.getArgument(0);
            map.put(TEST_ENVIRONMENT_KEY, TEST_ENVIRONMENT_VALUE);
            return true;
        }).when(mSimpleMapLimitation).tryToAddValue(
            any(MeasuredJsonMap.class), eq(TEST_ENVIRONMENT_KEY), eq(TEST_ENVIRONMENT_VALUE)
        );
        mErrorEnvironment.put(TEST_ENVIRONMENT_KEY, TEST_ENVIRONMENT_VALUE);
        mErrorEnvironment.clear();
        assertThat(mErrorEnvironment.getEnvironmentValues()).isEmpty();
        assertThat(mErrorEnvironment.toJsonString()).isNull();
    }

    @Test
    public void writesUnderLockAndSerializesAnIndependentSnapshot() {
        doAnswer(invocation -> {
            assertThat(Thread.holdsLock(mErrorEnvironment)).isTrue();
            MeasuredJsonMap values = invocation.getArgument(0);
            values.put(TEST_ENVIRONMENT_KEY, invocation.getArgument(2));
            return true;
        }).when(mSimpleMapLimitation).tryToAddValue(
            any(MeasuredJsonMap.class), eq(TEST_ENVIRONMENT_KEY), anyString()
        );

        try (MockedConstruction<JSONObject> json = mockConstruction(JSONObject.class, (mock, context) -> {
            assertThat(Thread.holdsLock(mErrorEnvironment)).isFalse();
            MeasuredJsonMap snapshot = (MeasuredJsonMap) context.arguments().get(0);
            mErrorEnvironment.put(TEST_ENVIRONMENT_KEY, "updated");
            assertThat(snapshot).containsEntry(TEST_ENVIRONMENT_KEY, TEST_ENVIRONMENT_VALUE);
        })) {
            mErrorEnvironment.put(TEST_ENVIRONMENT_KEY, TEST_ENVIRONMENT_VALUE);
            mErrorEnvironment.toJsonString();
            assertThat(json.constructed()).hasSize(1);
        }
    }
}
