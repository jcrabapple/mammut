package org.joinmastodon.android.utils;

import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Parcel;
import android.os.Parcelable;

import org.joinmastodon.android.model.FilterContext;
import org.joinmastodon.android.model.StatusPrivacy;
import org.joinmastodon.android.model.StatusQuotePolicy;
import org.junit.Test;

import java.util.ArrayList;
import java.util.EnumSet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class BundleIntentCompatTest{

	private static class TestParcelable implements Parcelable{
		final String value;

		TestParcelable(String value){
			this.value=value;
		}

		@Override
		public int describeContents(){
			return 0;
		}

		@Override
		public void writeToParcel(Parcel dest, int flags){}
	}

	private static class OtherParcelable implements Parcelable{
		@Override
		public int describeContents(){
			return 0;
		}

		@Override
		public void writeToParcel(Parcel dest, int flags){}
	}

	@Test
	public void returnsNullForNullBundleAndNullIntent(){
		assertNull(BundleIntentCompat.getParcelable(null, "key", Parcelable.class));
		assertNull(BundleIntentCompat.getParcelableArrayList(null, "key", Parcelable.class));
		assertNull(BundleIntentCompat.getSerializable(null, "key", StatusPrivacy.class));
		assertNull(BundleIntentCompat.getEnumSet(null, "key", FilterContext.class));
		assertNull(BundleIntentCompat.getParcelableExtra(null, "key", Parcelable.class));
		assertNull(BundleIntentCompat.getParcelableArrayListExtra(null, "key", Parcelable.class));
	}

	@Test
	public void returnsNullForNullKeys(){
		assertNull(BundleIntentCompat.getParcelable((Bundle) null, null, Uri.class));
		assertNull(BundleIntentCompat.getParcelableArrayList((Bundle) null, null, Uri.class));
		assertNull(BundleIntentCompat.getSerializable((Bundle) null, null, StatusQuotePolicy.class));
		assertNull(BundleIntentCompat.getEnumSet((Bundle) null, null, FilterContext.class));
		assertNull(BundleIntentCompat.getParcelableExtra((Intent) null, null, Uri.class));
		assertNull(BundleIntentCompat.getParcelableArrayListExtra((Intent) null, null, Uri.class));
	}

	@Test
	public void selectsTypedApiStartingAtUpsideDownCake(){
		assertFalse(BundleIntentCompat.useTypedApi(Build.VERSION_CODES.M));
		assertFalse(BundleIntentCompat.useTypedApi(Build.VERSION_CODES.S_V2));
		assertFalse(BundleIntentCompat.useTypedApi(Build.VERSION_CODES.TIRAMISU));
		assertTrue(BundleIntentCompat.useTypedApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE));
		assertTrue(BundleIntentCompat.useTypedApi(35));
	}

	@Test
	public void castValueHandlesMissingMatchingAndMismatchedTypes(){
		assertNull(BundleIntentCompat.castValue(null, TestParcelable.class));
		assertNull(BundleIntentCompat.castValue(null, StatusPrivacy.class));

		TestParcelable parcelable=new TestParcelable("ok");
		assertSame(parcelable, BundleIntentCompat.castValue(parcelable, TestParcelable.class));
		assertSame(parcelable, BundleIntentCompat.castValue(parcelable, Parcelable.class));
		assertNull(BundleIntentCompat.castValue(parcelable, OtherParcelable.class));

		assertEquals(StatusPrivacy.UNLISTED, BundleIntentCompat.castValue(StatusPrivacy.UNLISTED, StatusPrivacy.class));
		assertNull(BundleIntentCompat.castValue(StatusPrivacy.UNLISTED, StatusQuotePolicy.class));
	}

	@Test
	public void castParcelableArrayListValidatesElementTypesAndPreservesNulls(){
		assertNull(BundleIntentCompat.castParcelableArrayList(null, TestParcelable.class));

		ArrayList<Parcelable> empty=new ArrayList<>();
		ArrayList<TestParcelable> emptyResult=BundleIntentCompat.castParcelableArrayList(empty, TestParcelable.class);
		assertNotNull(emptyResult);
		assertTrue(emptyResult.isEmpty());

		TestParcelable first=new TestParcelable("a");
		TestParcelable second=new TestParcelable("b");
		ArrayList<Parcelable> valid=new ArrayList<>();
		valid.add(first);
		valid.add(null);
		valid.add(second);

		ArrayList<TestParcelable> typed=BundleIntentCompat.castParcelableArrayList(valid, TestParcelable.class);
		assertNotNull(typed);
		assertEquals(3, typed.size());
		assertSame(first, typed.get(0));
		assertNull(typed.get(1));
		assertSame(second, typed.get(2));

		ArrayList<Parcelable> passThrough=BundleIntentCompat.castParcelableArrayList(valid, Parcelable.class);
		assertNotNull(passThrough);
		assertEquals(3, passThrough.size());
		assertSame(first, passThrough.get(0));

		ArrayList<Parcelable> mixed=new ArrayList<>();
		mixed.add(first);
		mixed.add(new OtherParcelable());
		assertNull(BundleIntentCompat.castParcelableArrayList(mixed, TestParcelable.class));
	}

	@Test
	public void toTypedEnumSetValidatesElementsAndRejectsWrongEnumType(){
		assertNull(BundleIntentCompat.toTypedEnumSet(null, FilterContext.class));

		EnumSet<FilterContext> empty=EnumSet.noneOf(FilterContext.class);
		EnumSet<FilterContext> emptyResult=BundleIntentCompat.toTypedEnumSet(empty, FilterContext.class);
		assertNotNull(emptyResult);
		assertTrue(emptyResult.isEmpty());

		EnumSet<FilterContext> populated=EnumSet.of(FilterContext.HOME, FilterContext.NOTIFICATIONS);
		EnumSet<FilterContext> populatedResult=BundleIntentCompat.toTypedEnumSet(populated, FilterContext.class);
		assertEquals(populated, populatedResult);
		assertNotSame(populated, populatedResult);

		EnumSet<StatusPrivacy> wrongEnum=EnumSet.of(StatusPrivacy.PUBLIC);
		assertNull(BundleIntentCompat.toTypedEnumSet(wrongEnum, FilterContext.class));

		assertNull(BundleIntentCompat.toTypedEnumSet("not-an-enum-set", FilterContext.class));
	}
}
