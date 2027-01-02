package org.joinmastodon.android.utils;

import android.os.Build;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class PackageManagerCompatTest{

	@Test
	public void selectsTypedFlagsApiStartingAtTiramisu(){
		assertFalse(PackageManagerCompat.useTypedFlagsApi(Build.VERSION_CODES.M));
		assertFalse(PackageManagerCompat.useTypedFlagsApi(Build.VERSION_CODES.S_V2));
		assertTrue(PackageManagerCompat.useTypedFlagsApi(Build.VERSION_CODES.TIRAMISU));
		assertTrue(PackageManagerCompat.useTypedFlagsApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE));
		assertTrue(PackageManagerCompat.useTypedFlagsApi(36));
	}
}
