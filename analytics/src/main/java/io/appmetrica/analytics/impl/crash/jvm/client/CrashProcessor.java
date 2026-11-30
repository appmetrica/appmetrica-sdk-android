package io.appmetrica.analytics.impl.crash.jvm.client;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import io.appmetrica.analytics.ICrashTransformer;
import io.appmetrica.analytics.impl.ExtraMetaInfoRetriever;

public abstract class CrashProcessor implements ICrashProcessor {

    public interface Rule {
        boolean shouldReportCrash(Throwable exception);
    }

    @NonNull
    private final Rule mRule;
    @Nullable
    private final ICrashTransformer mCustomCrashTransformer;
    @NonNull
    private final ExtraMetaInfoRetriever extraMetaInfoRetriever;

    CrashProcessor(@NonNull Rule rule,
                   @Nullable ICrashTransformer customCrashTransformer,
                   @NonNull ExtraMetaInfoRetriever extraMetaInfoRetriever) {
        mRule = rule;
        mCustomCrashTransformer = customCrashTransformer;
        this.extraMetaInfoRetriever = extraMetaInfoRetriever;
    }

    @Override
    public void processCrash(@Nullable Throwable originalException, @NonNull AllThreads allThreads) {
        if (!mRule.shouldReportCrash(originalException)) {
            return;
        }
        UnhandledException crash = createUnhandledException(
            originalException, allThreads, mCustomCrashTransformer, extraMetaInfoRetriever
        );
        if (crash != null) {
            sendCrash(crash);
        }
    }

    @Nullable
    public static UnhandledException createUnhandledException(
        @Nullable Throwable originalException,
        @NonNull AllThreads allThreads,
        @Nullable ICrashTransformer crashTransformer,
        @NonNull ExtraMetaInfoRetriever extraMetaInfoRetriever
    ) {
        Throwable throwableToSend = originalException;
        if (crashTransformer != null && throwableToSend != null) {
            throwableToSend = crashTransformer.process(throwableToSend);
            if (throwableToSend == null) {
                return null;
            }
        }
        return UnhandledExceptionFactory.getUnhandledExceptionFromJava(
            throwableToSend,
            allThreads,
            null,
            extraMetaInfoRetriever.getBuildId(),
            extraMetaInfoRetriever.isOffline()
        );
    }

    abstract void sendCrash(@NonNull UnhandledException unhandledException);

    @VisibleForTesting
    public Rule getRule() {
        return mRule;
    }

    @VisibleForTesting
    @Nullable
    public ICrashTransformer getCrashTransformer() {
        return mCustomCrashTransformer;
    }
}
