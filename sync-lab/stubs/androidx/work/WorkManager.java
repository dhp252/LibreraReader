package androidx.work;
public class WorkManager { public static WorkManager getInstance(android.content.Context c) { return new WorkManager(); } public void enqueueUniqueWork(String n, ExistingWorkPolicy p, OneTimeWorkRequest r) { } }
