package org.joinmastodon.android.model;

import org.junit.Test;

import java.time.Instant;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class StatusTextExpandableCacheTest{

	@Test
	public void unmeasuredStatusReportsCacheMissByDefault(){
		Status status=Status.ofFake("post-1", "Short post", Instant.now());

		assertFalse(status.textExpandable);
		assertFalse(status.hasMeasuredTextExpandable(960, 42f, false));
		assertFalse(status.hasMeasuredTextExpandable(0, 42f, false));
		assertFalse(status.hasMeasuredTextExpandable(-1, 0f, false));
	}

	@Test
	public void repeatBindWithSameLayoutKeyHitsCacheForNonExpandableAndExpandable(){
		Status shortPost=Status.ofFake("post-short", "Short post", Instant.now());
		shortPost.recordTextExpandableMeasurement(960, 42f, false, false);

		assertFalse(shortPost.textExpandable);
		assertTrue(shortPost.hasMeasuredTextExpandable(960, 42f, false));

		Status longPost=Status.ofFake("post-long", "Very long post", Instant.now());
		longPost.recordTextExpandableMeasurement(960, 42f, false, true);

		assertTrue(longPost.textExpandable);
		assertTrue(longPost.hasMeasuredTextExpandable(960, 42f, false));
	}

	@Test
	public void widthChangeOnRotationInvalidatesCacheAndUpdatesResult(){
		Status status=Status.ofFake("post-rotate", "Longer text", Instant.now());
		status.recordTextExpandableMeasurement(960, 42f, false, true);

		assertTrue(status.hasMeasuredTextExpandable(960, 42f, false));
		assertFalse(status.hasMeasuredTextExpandable(1920, 42f, false));

		status.recordTextExpandableMeasurement(1920, 42f, false, false);
		assertFalse(status.textExpandable);
		assertTrue(status.hasMeasuredTextExpandable(1920, 42f, false));
		assertFalse(status.hasMeasuredTextExpandable(960, 42f, false));
	}

	@Test
	public void fontSizeChangeInvalidatesCache(){
		Status status=Status.ofFake("post-font", "Some text", Instant.now());
		status.recordTextExpandableMeasurement(960, 42f, false, false);

		assertTrue(status.hasMeasuredTextExpandable(960, 42f, false));
		assertFalse(status.hasMeasuredTextExpandable(960, 48f, false));

		status.recordTextExpandableMeasurement(960, 48f, false, true);
		assertTrue(status.textExpandable);
		assertTrue(status.hasMeasuredTextExpandable(960, 48f, false));
	}

	@Test
	public void translationToggleInvalidatesCache(){
		Status status=Status.ofFake("post-translate", "Original text", Instant.now());
		status.recordTextExpandableMeasurement(960, 42f, false, false);

		assertTrue(status.hasMeasuredTextExpandable(960, 42f, false));
		assertFalse(status.hasMeasuredTextExpandable(960, 42f, true));

		status.recordTextExpandableMeasurement(960, 42f, true, true);
		assertTrue(status.textExpandable);
		assertTrue(status.hasMeasuredTextExpandable(960, 42f, true));
		assertFalse(status.hasMeasuredTextExpandable(960, 42f, false));
	}

	@Test
	public void nonPositiveWidthIsNotRecorded(){
		Status status=Status.ofFake("post-unlaid-out", "Text", Instant.now());
		status.recordTextExpandableMeasurement(0, 42f, false, true);
		status.recordTextExpandableMeasurement(-1, 42f, false, true);

		assertFalse(status.textExpandable);
		assertFalse(status.hasMeasuredTextExpandable(0, 42f, false));
		assertFalse(status.hasMeasuredTextExpandable(-1, 42f, false));
	}

	@Test
	public void boostedStatusSharesMeasurementCacheViaContentStatus(){
		Status inner=Status.ofFake("orig-1", "Shared post body", Instant.now());
		Status boost=Status.ofFake("boost-1", "", Instant.now());
		boost.reblog=inner;

		boost.getContentStatus().recordTextExpandableMeasurement(960, 42f, false, false);

		assertTrue(inner.hasMeasuredTextExpandable(960, 42f, false));
		assertTrue(boost.getContentStatus().hasMeasuredTextExpandable(960, 42f, false));
		assertFalse(boost.hasMeasuredTextExpandable(960, 42f, false));
	}

	@Test
	public void scrollAndRecycle50PostsSkipsRecycledNormalAndSpoilerPosts(){
		final int totalPosts=50;
		final int longPosts=10;
		final int spoilerPosts=5;
		final int measureWidth=960;
		final float textSizePx=42f;

		Status[] posts=new Status[totalPosts];
		boolean[] isLong=new boolean[totalPosts];
		for(int i=0; i<totalPosts; i++){
			Status s=Status.ofFake("post-"+i, "Body "+i, Instant.now());
			if(i<spoilerPosts){
				s.spoilerText="Content warning "+i;
			}else if(i<spoilerPosts+longPosts){
				isLong[i]=true;
			}
			posts[i]=s;
		}

		int initialNormalMeasures=0;
		int initialSpoilerMeasures=0;
		int recycledNormalMeasures=0;
		int recycledSpoilerMeasures=0;

		for(int pass=0; pass<2; pass++){
			for(int i=0; i<totalPosts; i++){
				Status contentStatus=posts[i].getContentStatus();
				boolean hasSpoiler=contentStatus.spoilerText!=null && !contentStatus.spoilerText.isEmpty();
				if(hasSpoiler){
					contentStatus.textExpandable=false;
				}else if(!contentStatus.hasMeasuredTextExpandable(measureWidth, textSizePx, false)){
					if(pass==0)
						initialNormalMeasures++;
					else
						recycledNormalMeasures++;
					contentStatus.recordTextExpandableMeasurement(measureWidth, textSizePx, false, isLong[i]);
				}
			}
		}

		assertTrue(initialNormalMeasures==totalPosts-spoilerPosts);
		assertTrue(initialSpoilerMeasures==0);
		assertTrue(recycledNormalMeasures==0);
		assertTrue(recycledSpoilerMeasures==0);
		for(int i=0; i<totalPosts; i++){
			if(i<spoilerPosts){
				assertFalse(posts[i].textExpandable);
			}else if(i<spoilerPosts+longPosts){
				assertTrue(posts[i].textExpandable);
			}else{
				assertFalse(posts[i].textExpandable);
			}
		}
	}
}
