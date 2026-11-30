package io.appmetrica.analytics.impl;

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
        verify(mSimpleMapLimitation).tryToAddValue(mErrorEnvironment.getEnvironmentValues(), TEST_ENVIRONMENT_KEY, TEST_ENVIRONMENT_VALUE);
    }

    @Test
    public void testClear() {
        mErrorEnvironment.getEnvironmentValues().put(TEST_ENVIRONMENT_KEY, TEST_ENVIRONMENT_VALUE);
        mErrorEnvironment.clear();
        assertThat(mErrorEnvironment.getEnvironmentValues()).isEmpty();
        assertThat(mErrorEnvironment.toJsonString()).isNull();
    }

    @Test
    public void writeAndSerializationUseTheSharedEnvironmentLock() {
        doAnswer(invocation -> {
            assertThat(Thread.holdsLock(mErrorEnvironment)).isTrue();
            mErrorEnvironment.getEnvironmentValues().put(TEST_ENVIRONMENT_KEY, TEST_ENVIRONMENT_VALUE);
            return true;
        }).when(mSimpleMapLimitation).tryToAddValue(
            mErrorEnvironment.getEnvironmentValues(),
            TEST_ENVIRONMENT_KEY,
            TEST_ENVIRONMENT_VALUE
        );

        try (MockedConstruction<JSONObject> json = mockConstruction(JSONObject.class, (mock, context) ->
            assertThat(Thread.holdsLock(mErrorEnvironment)).isTrue()
        )) {
            mErrorEnvironment.put(TEST_ENVIRONMENT_KEY, TEST_ENVIRONMENT_VALUE);
            mErrorEnvironment.toJsonString();
            assertThat(json.constructed()).hasSize(1);
        }
    }
}
