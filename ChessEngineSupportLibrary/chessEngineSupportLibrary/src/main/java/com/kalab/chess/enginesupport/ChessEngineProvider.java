/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.kalab.chess.enginesupport;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.util.Log;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;

public class ChessEngineProvider extends ContentProvider {

	private static final String MIME_TYPE = "application/x-chess-engine";
	private static final String UNSUPPORTED = "Not supported by this provider";
	private static final String TAG = ChessEngineProvider.class.getSimpleName();

	@Override
	public boolean onCreate() {
		return true;
	}

	@Override
	public AssetFileDescriptor openAssetFile(Uri uri, String mode)
			throws FileNotFoundException {
		Context context = getContext();
		String fileName = uri.getLastPathSegment();
		if (context == null || fileName == null || fileName.isEmpty()) {
			throw new FileNotFoundException();
		}
		if (fileName.indexOf('/') >= 0 || fileName.indexOf('\0') >= 0
				|| ".".equals(fileName) || "..".equals(fileName)) {
			throw new FileNotFoundException("Invalid engine file name");
		}
		try {
			return context.getAssets().openFd(fileName);
		} catch (IOException e) {
			Log.d(TAG,
					"Engine file <"
							+ fileName
							+ "> was not found in assets, trying to load from libraries.");
		}

		File libDir;
		File libFile;
		try {
			libDir = new File(context.getApplicationInfo().nativeLibraryDir).getCanonicalFile();
			libFile = new File(libDir, fileName).getCanonicalFile();
		} catch (IOException ex) {
			String msg = "Error resolving file <" + fileName + ">.";
			Log.e(TAG, msg, ex);
			throw new FileNotFoundException(msg + "\n"
					+ ex.getLocalizedMessage());
		}
		if (!libDir.equals(libFile.getParentFile())) {
			throw new FileNotFoundException("Invalid engine file path");
		}
		try {
			return new AssetFileDescriptor(openLibFile(libFile), 0, AssetFileDescriptor.UNKNOWN_LENGTH);
		} catch (IOException ex) {
			String msg = "Error opening file <" + fileName + ">.";
			Log.e(TAG, msg, ex);
			throw new FileNotFoundException(msg + "\n"
					+ ex.getLocalizedMessage());
		}
	}

	public ParcelFileDescriptor openLibFile(File f)
			throws FileNotFoundException {
		return ParcelFileDescriptor
				.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
	}

	@Override
	public String getType(Uri uri) {
		return MIME_TYPE;
	}

	@Override
	public Cursor query(Uri uri, String[] projection, String selection,
						String[] selectionArgs, String sortOrder) {
		throw new UnsupportedOperationException(UNSUPPORTED);
	}

	@Override
	public int delete(Uri uri, String selection, String[] selectionArgs) {
		throw new UnsupportedOperationException(UNSUPPORTED);
	}

	@Override
	public Uri insert(Uri uri, ContentValues values) {
		throw new UnsupportedOperationException(UNSUPPORTED);
	}

	@Override
	public int update(Uri uri, ContentValues values, String selection,
					  String[] selectionArgs) {
		throw new UnsupportedOperationException(UNSUPPORTED);
	}
}
