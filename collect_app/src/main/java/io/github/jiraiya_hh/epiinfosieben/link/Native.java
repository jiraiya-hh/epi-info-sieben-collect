package io.github.jiraiya_hh.epiinfosieben.link;

import android.content.Context;

/** The Rust part (phone-helper/src/android.rs of Epi Info Sieben). Text answers are empty when all is well. */
public final class Native {
	static {
		System.loadLibrary("sieben_link");
	}

	private Native() {}

	/** Opens the lines to the computers kept in this file. Again: does nothing. */
	public static native String start(Context application, String file);

	public static native void stop();

	public static native String add(String code);

	public static native String remove(String key);

	/** The text of the QR code in a picture of grey values, or nothing. */
	public static native String picture(byte[] grey, int width);

	/** JSON, a list of computers; empty text when turned off. */
	public static native String state();

	public static native void tryAll();

	public static native void networkChanged();

	/** Opens the forms kept in this folder, and lets ODK Collect come. */
	public static native String serve(String folder);

	/** Whether it is this app that listens where ODK Collect is sent. */
	public static native boolean serving();

	/** JSON: the forms, or "wrong" and why. */
	public static native String forms();

	/** Opens a file from the base. JSON: "form", "arrived", or "wrong". */
	public static native String open(byte[] file);

	/** Locks the waiting records. JSON: "files" and "records", or "wrong". */
	public static native String make(String form, String folder, String stamp);

	/** The base lost its records: its receipts no longer count. */
	public static native String again(String form);

	/** Keeps the name of the person or place. */
	public static native String call(String name);

	/** Removes a form and its records. */
	public static native String forget(String form);
}
