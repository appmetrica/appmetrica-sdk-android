package io.appmetrica.analytics.impl.component.session;

import android.content.Context;
import android.os.SystemClock;
import io.appmetrica.analytics.coreutils.internal.time.TimeProvider;
import io.appmetrica.analytics.impl.CoreServiceEvent;
import io.appmetrica.analytics.impl.InternalEvents;
import io.appmetrica.analytics.impl.component.ComponentUnit;
import io.appmetrica.analytics.impl.db.DatabaseHelper;
import io.appmetrica.analytics.impl.db.VitalComponentDataProvider;
import io.appmetrica.analytics.impl.db.preferences.PreferencesComponentDbStorage;
import io.appmetrica.analytics.impl.db.preferences.PreferencesServiceDbStorage;
import io.appmetrica.analytics.impl.events.ConditionalEventTrigger;
import io.appmetrica.analytics.impl.request.ReportRequestConfig;
import io.appmetrica.analytics.impl.utils.ServerTime;
import io.appmetrica.analytics.logger.appmetrica.internal.PublicLogger;
import io.appmetrica.gradle.testutils.CommonTest;
import io.appmetrica.analytics.testutils.GlobalServiceLocatorRule;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentMatcher;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.shadows.ShadowSystemClock;

import static io.appmetrica.analytics.impl.InternalEvents.EVENT_TYPE_REGULAR;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@RunWith(RobolectricTestRunner.class)
public class SessionManagerTest extends CommonTest {

    private static final long INITIAL_SESSION_ID = 1000202;

    @Mock
    private PublicLogger publicLogger;
    @Mock
    private SessionIDProvider sessionIDProvider;

    private final Context mContext = RuntimeEnvironment.getApplication().getApplicationContext();

    @Mock
    private ComponentUnit mComponentUnit;
    @Mock
    private DatabaseHelper mDbHelper;
    @Mock
    private SessionRequestParams sessionRequestParams;
    private SessionManagerStateMachine mManager;
    private ISessionFactory mForegroundSessionFactory;
    private ISessionFactory mBackgroundSessionFactory;
    private ISessionFactory sessionFromPastFactory;

    @Rule
    public GlobalServiceLocatorRule mRule = new GlobalServiceLocatorRule();

    @Before
    public void setUp() {
        MockitoAnnotations.openMocks(this);
        mForegroundSessionFactory = new MockSessionFactory(SessionType.FOREGROUND);
        mBackgroundSessionFactory = new MockSessionFactory(SessionType.BACKGROUND);
        sessionFromPastFactory = new MockSessionFactory(SessionType.BACKGROUND);

        when(mComponentUnit.getContext()).thenReturn(mContext);
        when(mComponentUnit.getDbHelper()).thenReturn(mDbHelper);
        when(mComponentUnit.getFreshReportRequestConfig()).thenReturn(mock(ReportRequestConfig.class));
        when(mComponentUnit.getEventTrigger()).thenReturn(mock(ConditionalEventTrigger.class));
        when(mComponentUnit.getVitalComponentDataProvider()).thenReturn(mock(VitalComponentDataProvider.class));
        when(mComponentUnit.getComponentPreferences()).thenReturn(mock(PreferencesComponentDbStorage.class));
        when(mComponentUnit.getPublicLogger()).thenReturn(publicLogger);

        ServerTime.getInstance().init(mock(PreferencesServiceDbStorage.class), mock(TimeProvider.class));
        doReturn(INITIAL_SESSION_ID).when(sessionIDProvider).getNextSessionId();
        mManager = new SessionManagerStateMachine(
            mComponentUnit,
            mock(SessionManagerStateMachine.EventSaver.class),
            mForegroundSessionFactory,
            mBackgroundSessionFactory,
            sessionFromPastFactory
        );
    }

    @Test
    public void testSessionStateValidForNewForegroundSession() {
        CoreServiceEvent serviceEvent = new CoreServiceEvent();
        serviceEvent.setType(EVENT_TYPE_REGULAR.getTypeId());

        mManager.stopCurrentSessionDueToCrash(new CoreServiceEvent());
        mManager.heartbeat(serviceEvent); //alive report

        SessionState sessionState = mManager.getCurrentSessionState(new CoreServiceEvent());

        assertThat(sessionState.getSessionId()).isEqualTo(
            mManager.getSomeSession(new CoreServiceEvent()).getId()
        );
        assertThat(sessionState.getSessionType()).isEqualTo(SessionType.FOREGROUND);
        assertThat(sessionState.getReportId()).isEqualTo(1);
        assertThat(sessionState.getReportTime()).isEqualTo(0);
    }

    @Test
    public void testAliveReportForForegroundSessionCreated() throws Exception {
        SessionManagerStateMachine.EventSaver saver = mock(SessionManagerStateMachine.EventSaver.class);
        SessionManagerStateMachine sessionManager = new SessionManagerStateMachine(mComponentUnit, sessionIDProvider, saver);
        sessionManager.heartbeat(new CoreServiceEvent());

        sessionManager.stopCurrentSessionDueToCrash(mock(CoreServiceEvent.class));
        verify(saver, times(1)).saveEvent(argThat(new ArgumentMatcher<CoreServiceEvent>() {
            @Override
            public boolean matches(CoreServiceEvent serviceEvent) {
                return serviceEvent.getType() == InternalEvents.EVENT_TYPE_START.getTypeId();
            }
        }), any(SessionState.class));
    }

    @Test
    public void testForegroundSessionNotCreatedIfPrevValid() throws Exception {
        ISessionFactory foregroundSessionFactory = spy(new MockSessionFactory(SessionType.FOREGROUND));
        ISessionFactory backgroundSessionFactory = spy(new MockSessionFactory(SessionType.BACKGROUND));
        SessionManagerStateMachine.EventSaver saver = mock(SessionManagerStateMachine.EventSaver.class);

        SessionManagerStateMachine sessionManager = new SessionManagerStateMachine(
            mComponentUnit,
            saver,
            foregroundSessionFactory,
            backgroundSessionFactory,
            sessionFromPastFactory
        );

        sessionManager.heartbeat(new CoreServiceEvent());
        sessionManager.heartbeat(new CoreServiceEvent());

        verify(foregroundSessionFactory, times(1)).create(any(SessionArguments.class));
        verify(backgroundSessionFactory, never()).create(any(SessionArguments.class));
    }

    @Test
    public void testAliveReportForForegroundSessionCreatedAfterNewBackground() throws Exception {
        SessionManagerStateMachine.EventSaver saver = mock(SessionManagerStateMachine.EventSaver.class);
        SessionManagerStateMachine sessionManager = new SessionManagerStateMachine(mComponentUnit, sessionIDProvider, saver);

        sessionManager.heartbeat(new CoreServiceEvent());
        sessionManager.stopCurrentSessionDueToCrash(new CoreServiceEvent());
        sessionManager.getSomeSession(new CoreServiceEvent());

        assertThat(sessionManager.getState()).isEqualTo(SessionManagerStateMachine.State.BACKGROUND);
        verify(saver, times(1)).saveEvent(argThat(new ArgumentMatcher<CoreServiceEvent>() {
            @Override
            public boolean matches(CoreServiceEvent serviceEvent) {
                return serviceEvent.getType() == InternalEvents.EVENT_TYPE_START.getTypeId();
            }
        }), any(SessionState.class));
    }

    @Test
    public void testStubForNativeCrash() {
        final long timestamp = 1357986L;
        final long elapsedRealtime = 200500L;
        DatabaseHelper dbHelper = mock(DatabaseHelper.class);
        when(mComponentUnit.getDbHelper()).thenReturn(dbHelper);
        SessionRequestParams sessionRequestParams = mock(SessionRequestParams.class);
        SessionState session = new SessionManagerStateMachine(mComponentUnit, sessionIDProvider,
            mock(SessionManagerStateMachine.EventSaver.class)
        ).createBackgroundSessionFromPast(elapsedRealtime, timestamp, sessionRequestParams);

        assertThat(session.getSessionId()).isEqualTo(INITIAL_SESSION_ID);
        assertThat(session.getSessionType()).isEqualTo(SessionType.BACKGROUND);
        assertThat(session.getReportId()).isEqualTo(SessionDefaults.INITIAL_REPORT_ID);
        assertThat(session.getReportTime()).isZero();
        verify(dbHelper).newSessionFromPast(INITIAL_SESSION_ID, SessionType.BACKGROUND, TimeUnit.MILLISECONDS.toSeconds(timestamp), sessionRequestParams);

        verify(sessionIDProvider).getNextSessionId();
    }

    @Test
    public void liveCrashStartsNewSessionAfterFileCrash() {
        assertLiveCrashStartsNewSessionAfterFileCrash(false);
    }

    @Test
    public void liveCrashStartsNewSessionAfterReloadingFileCrashSession() {
        assertLiveCrashStartsNewSessionAfterFileCrash(true);
    }

    @Test
    public void lateFileCrashKeepsActiveBackgroundSession() {
        SessionManagerStateMachine manager = createManagerWithPersistentSessions();
        long timestamp = 1_700_000_000_000L;
        SessionState active = manager.getCurrentSessionState(eventAt(EVENT_TYPE_REGULAR, timestamp));

        SessionState file = manager.peekCurrentSessionState(eventAt(
            InternalEvents.EVENT_TYPE_EXCEPTION_UNHANDLED_FROM_FILE, timestamp
        ));

        assertThat(file.getSessionId()).isEqualTo(active.getSessionId());
        assertThat(manager.getCurrentSessionState(eventAt(EVENT_TYPE_REGULAR, timestamp)).getSessionId())
            .isEqualTo(active.getSessionId());
        verify(mDbHelper, never()).newSessionFromPast(anyLong(), any(), anyLong(), any());
    }

    private void assertLiveCrashStartsNewSessionAfterFileCrash(boolean reload) {
        SessionManagerStateMachine manager = createManagerWithPersistentSessions();
        long fileTimestamp = 1_700_000_000_000L;
        CoreServiceEvent previousCrash = eventAt(InternalEvents.EVENT_TYPE_EXCEPTION_UNHANDLED_PROTOBUF, fileTimestamp);
        manager.getCurrentSessionState(previousCrash);
        manager.stopCurrentSessionDueToCrash(previousCrash);

        SessionState file = manager.peekCurrentSessionState(eventAt(
            InternalEvents.EVENT_TYPE_EXCEPTION_UNHANDLED_FROM_FILE, fileTimestamp
        ));
        assertThat(file.getSessionId()).isEqualTo(INITIAL_SESSION_ID + 1);
        assertThat(file.getReportTime()).isZero();
        verify(mDbHelper).newSessionFromPast(
            file.getSessionId(), SessionType.BACKGROUND, TimeUnit.MILLISECONDS.toSeconds(fileTimestamp),
            sessionRequestParams
        );

        if (reload) {
            manager = new SessionManagerStateMachine(
                mComponentUnit, sessionIDProvider, mock(SessionManagerStateMachine.EventSaver.class)
            );
        }
        ShadowSystemClock.advanceBy(Duration.ofSeconds(35));
        long liveTimestamp = fileTimestamp + TimeUnit.SECONDS.toMillis(3635);
        SessionState live = manager.getCurrentSessionState(eventAt(
            InternalEvents.EVENT_TYPE_EXCEPTION_UNHANDLED_PROTOBUF, liveTimestamp
        ));

        assertThat(live.getSessionId()).isEqualTo(INITIAL_SESSION_ID + 2);
        assertThat(live.getReportTime()).isZero();
        verify(mDbHelper).newSession(
            live.getSessionId(), SessionType.BACKGROUND, TimeUnit.MILLISECONDS.toSeconds(liveTimestamp)
        );
        assertThat(manager.getCurrentSessionState(eventAt(EVENT_TYPE_REGULAR, liveTimestamp)).getSessionId())
            .isEqualTo(live.getSessionId());
    }

    private SessionManagerStateMachine createManagerWithPersistentSessions() {
        PreferencesComponentDbStorage preferences = mComponentUnit.getComponentPreferences();
        Map<String, String> persistedSessions = new HashMap<>();
        when(preferences.getSessionParameters(anyString()))
            .thenAnswer(invocation -> persistedSessions.get(invocation.getArgument(0)));
        when(preferences.putSessionParameters(anyString(), anyString())).thenAnswer(invocation -> {
            persistedSessions.put(invocation.getArgument(0), invocation.getArgument(1));
            return preferences;
        });

        when(sessionRequestParams.areParamsSameAsInConfig(any())).thenReturn(true);
        when(mDbHelper.getSessionRequestParams(anyLong(), any())).thenReturn(sessionRequestParams);
        when(sessionIDProvider.getNextSessionId())
            .thenReturn(INITIAL_SESSION_ID, INITIAL_SESSION_ID + 1, INITIAL_SESSION_ID + 2, INITIAL_SESSION_ID + 3);
        return new SessionManagerStateMachine(
            mComponentUnit, sessionIDProvider, mock(SessionManagerStateMachine.EventSaver.class)
        );
    }

    private CoreServiceEvent eventAt(InternalEvents type, long timestamp) {
        CoreServiceEvent serviceEvent = new CoreServiceEvent();
        serviceEvent.setType(type.getTypeId());
        serviceEvent.setCreationTimestamp(timestamp);
        serviceEvent.setCreationElapsedRealtime(SystemClock.elapsedRealtime());
        return serviceEvent;
    }

    @Test
    public void testGetThresholdIdNullSession() {
        assertThat(mManager.getThresholdSessionIdForActualSessions()).isEqualTo(SessionIDProvider.SESSION_ID_MIN_LIMIT);
    }

    @Test
    public void testGetThresholdId() {
        SessionManagerStateMachine manager = new SessionManagerStateMachine(
            mComponentUnit,
            sessionIDProvider,
            mock(SessionManagerStateMachine.EventSaver.class)
        );
        manager.heartbeat(mock(CoreServiceEvent.class));
        doReturn(INITIAL_SESSION_ID + 10).when(sessionIDProvider).getNextSessionId();
        manager.heartbeat(mock(CoreServiceEvent.class));
        assertThat(manager.getThresholdSessionIdForActualSessions()).isEqualTo(INITIAL_SESSION_ID);
    }
}

