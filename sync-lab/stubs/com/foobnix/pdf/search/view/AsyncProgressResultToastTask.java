package com.foobnix.pdf.search.view;
public abstract class AsyncProgressResultToastTask { public AsyncProgressResultToastTask(android.app.Activity a, com.foobnix.android.utils.ResultResponse<Boolean> r) { } protected abstract Boolean doInBackground(Object... o); /** In the app on a thread of its own; here before it returns. */
 public void execute() { doInBackground(); } }
