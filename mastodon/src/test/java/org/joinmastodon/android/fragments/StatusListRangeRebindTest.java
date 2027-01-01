package org.joinmastodon.android.fragments;

import org.joinmastodon.android.ui.displayitems.StatusDisplayItem;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class StatusListRangeRebindTest{

	private static final class FakeDisplayItem extends StatusDisplayItem{
		final String label;

		FakeDisplayItem(String parentID, String label){
			super(parentID, null, null);
			this.label=label;
		}

		@Override
		public Type getType(){
			return Type.TEXT;
		}

		@Override
		public String toString(){
			return parentID+":"+label;
		}
	}

	private static final class RecordingNotifier implements BaseStatusListFragment.RangeChangeNotifier{
		final List<String> events=new ArrayList<>();

		@Override
		public void notifyItemRangeChanged(int positionStart, int itemCount){
			events.add("changed:"+positionStart+","+itemCount);
		}

		@Override
		public void notifyItemRangeInserted(int positionStart, int itemCount){
			events.add("inserted:"+positionStart+","+itemCount);
		}

		@Override
		public void notifyItemRangeRemoved(int positionStart, int itemCount){
			events.add("removed:"+positionStart+","+itemCount);
		}
	}

	private static FakeDisplayItem item(String parentID, String label){
		return new FakeDisplayItem(parentID, label);
	}

	private static List<String> labels(List<StatusDisplayItem> items){
		ArrayList<String> out=new ArrayList<>(items.size());
		for(StatusDisplayItem di:items){
			out.add(di.toString());
		}
		return out;
	}

	@Test
	public void singleMatchSameSizeReplacesFirstRangeAndNotifiesChanged(){
		ArrayList<StatusDisplayItem> displayItems=new ArrayList<>(Arrays.asList(
				item("a", "1"),
				item("b", "old1"),
				item("b", "old2"),
				item("c", "1"),
				item("b", "secondRange")
		));
		RecordingNotifier notifier=new RecordingNotifier();

		boolean matched=BaseStatusListFragment.rebindDisplayItemsForParent(
				displayItems,
				"b",
				()->Arrays.asList(item("b", "new1"), item("b", "new2")),
				false,
				null,
				null,
				null,
				notifier
		);

		assertTrue(matched);
		assertEquals(
				Arrays.asList("a:1", "b:new1", "b:new2", "c:1", "b:secondRange"),
				labels(displayItems)
		);
		assertEquals(Collections.singletonList("changed:1,2"), notifier.events);
	}

	@Test
	public void singleMatchGrowingRangeNotifiesChangedThenInserted(){
		ArrayList<StatusDisplayItem> displayItems=new ArrayList<>(Arrays.asList(
				item("a", "1"),
				item("b", "old1"),
				item("c", "1")
		));
		RecordingNotifier notifier=new RecordingNotifier();

		boolean matched=BaseStatusListFragment.rebindDisplayItemsForParent(
				displayItems,
				"b",
				()->Arrays.asList(item("b", "new1"), item("b", "new2"), item("b", "new3")),
				false,
				null,
				null,
				null,
				notifier
		);

		assertTrue(matched);
		assertEquals(
				Arrays.asList("a:1", "b:new1", "b:new2", "b:new3", "c:1"),
				labels(displayItems)
		);
		assertEquals(Arrays.asList("changed:1,1", "inserted:2,2"), notifier.events);
	}

	@Test
	public void singleMatchShrinkingRangeNotifiesChangedThenRemoved(){
		ArrayList<StatusDisplayItem> displayItems=new ArrayList<>(Arrays.asList(
				item("a", "1"),
				item("b", "old1"),
				item("b", "old2"),
				item("b", "old3"),
				item("c", "1")
		));
		RecordingNotifier notifier=new RecordingNotifier();

		boolean matched=BaseStatusListFragment.rebindDisplayItemsForParent(
				displayItems,
				"b",
				()->Collections.singletonList(item("b", "new1")),
				false,
				null,
				null,
				null,
				notifier
		);

		assertTrue(matched);
		assertEquals(Arrays.asList("a:1", "b:new1", "c:1"), labels(displayItems));
		assertEquals(Arrays.asList("changed:1,1", "removed:2,2"), notifier.events);
	}

	@Test
	public void singleMatchShrinkingToZeroStillNotifiesChangedZeroBeforeRemoved(){
		ArrayList<StatusDisplayItem> displayItems=new ArrayList<>(Arrays.asList(
				item("a", "1"),
				item("b", "old1"),
				item("b", "old2"),
				item("c", "1")
		));
		RecordingNotifier notifier=new RecordingNotifier();

		boolean matched=BaseStatusListFragment.rebindDisplayItemsForParent(
				displayItems,
				"b",
				Collections::emptyList,
				false,
				null,
				null,
				null,
				notifier
		);

		assertTrue(matched);
		assertEquals(Arrays.asList("a:1", "c:1"), labels(displayItems));
		assertEquals(Arrays.asList("changed:1,0", "removed:1,2"), notifier.events);
	}

	@Test
	public void noMatchOrNullParentIdReturnsFalseWithoutNotifying(){
		ArrayList<StatusDisplayItem> displayItems=new ArrayList<>(Arrays.asList(
				item("a", "1"),
				item(null, "nullParent"),
				item("c", "1")
		));
		RecordingNotifier notifier=new RecordingNotifier();

		assertFalse(BaseStatusListFragment.rebindDisplayItemsForParent(
				displayItems,
				"missing",
				()->Collections.singletonList(item("missing", "x")),
				false,
				null,
				null,
				null,
				notifier
		));
		assertFalse(BaseStatusListFragment.rebindDisplayItemsForParent(
				displayItems,
				null,
				()->Collections.singletonList(item("x", "x")),
				true,
				null,
				null,
				null,
				notifier
		));
		assertTrue(notifier.events.isEmpty());
		assertEquals(Arrays.asList("a:1", "null:nullParent", "c:1"), labels(displayItems));
	}

	@Test
	public void lifecycleHooksAndPreNotifyRunInExactOrder(){
		ArrayList<StatusDisplayItem> displayItems=new ArrayList<>(Arrays.asList(
				item("a", "1"),
				item("b", "old1"),
				item("b", "old2"),
				item("c", "1")
		));
		List<String> trace=new ArrayList<>();
		BaseStatusListFragment.RangeChangeNotifier notifier=new BaseStatusListFragment.RangeChangeNotifier(){
			@Override
			public void notifyItemRangeChanged(int positionStart, int itemCount){
				trace.add("notifyChanged:"+positionStart+","+itemCount);
			}

			@Override
			public void notifyItemRangeInserted(int positionStart, int itemCount){
				trace.add("notifyInserted:"+positionStart+","+itemCount);
			}

			@Override
			public void notifyItemRangeRemoved(int positionStart, int itemCount){
				trace.add("notifyRemoved:"+positionStart+","+itemCount);
			}
		};

		boolean matched=BaseStatusListFragment.rebindDisplayItemsForParent(
				displayItems,
				"b",
				()->{
					trace.add("build");
					return Collections.singletonList(item("b", "new1"));
				},
				false,
				removed->trace.add("removedHook:"+labels(new ArrayList<>(removed))),
				added->trace.add("addedHook:"+labels(new ArrayList<>(added))),
				(start, oldSize, newSize)->trace.add("beforeNotify:"+start+","+oldSize+"->"+newSize+",listSize="+displayItems.size()),
				notifier
		);

		assertTrue(matched);
		assertEquals(Arrays.asList(
				"removedHook:[b:old1, b:old2]",
				"build",
				"addedHook:[b:new1]",
				"beforeNotify:1,2->1,listSize=3",
				"notifyChanged:1,1",
				"notifyRemoved:2,1"
		), trace);
	}

	@Test
	public void multiRangeReplacesAllRangesSyncsCardGroupsBeforeNotifyAndAdvancesCursor(){
		ArrayList<StatusDisplayItem> displayItems=new ArrayList<>(Arrays.asList(
				item("header1", "h1"),
				item("s1", "old1a"),
				item("s1", "old1b"),
				item("header2", "h2"),
				item("s1", "old2a"),
				item("footer", "f")
		));
		ArrayList<Integer> cardGroups=new ArrayList<>(Arrays.asList(10, 10, 10, 20, 20, 20));
		ArrayList<StatusDisplayItem> replacedItems=new ArrayList<>();
		List<String> trace=new ArrayList<>();
		int[] invocation={0};

		BaseStatusListFragment.RangeChangeNotifier notifier=new BaseStatusListFragment.RangeChangeNotifier(){
			@Override
			public void notifyItemRangeChanged(int positionStart, int itemCount){
				assertEquals("cardGroups must be synced before notify", displayItems.size(), cardGroups.size());
				trace.add("changed:"+positionStart+","+itemCount);
			}

			@Override
			public void notifyItemRangeInserted(int positionStart, int itemCount){
				assertEquals("cardGroups must be synced before notify", displayItems.size(), cardGroups.size());
				trace.add("inserted:"+positionStart+","+itemCount);
			}

			@Override
			public void notifyItemRangeRemoved(int positionStart, int itemCount){
				assertEquals("cardGroups must be synced before notify", displayItems.size(), cardGroups.size());
				trace.add("removed:"+positionStart+","+itemCount);
			}
		};

		boolean matched=BaseStatusListFragment.rebindDisplayItemsForParent(
				displayItems,
				"s1",
				()->{
					int n=++invocation[0];
					List<StatusDisplayItem> built=n==1
							? Collections.singletonList(item("s1", "new1"))
							: Arrays.asList(item("s1", "new2a"), item("s1", "new2b"), item("s1", "new2c"));
					replacedItems.addAll(built);
					return built;
				},
				true,
				null,
				null,
				(start, oldSize, newSize)->{
					if(oldSize!=newSize){
						int cardId=cardGroups.get(start);
						List<Integer> groupSubList=cardGroups.subList(start, start+oldSize);
						groupSubList.clear();
						for(int k=0;k<newSize;k++)
							groupSubList.add(cardId);
						trace.add("syncCard:"+cardId+","+start+","+oldSize+"->"+newSize);
					}
				},
				notifier
		);

		assertTrue(matched);
		assertEquals(
				Arrays.asList("header1:h1", "s1:new1", "header2:h2", "s1:new2a", "s1:new2b", "s1:new2c", "footer:f"),
				labels(displayItems)
		);
		assertEquals(Arrays.asList(10, 10, 20, 20, 20, 20, 20), cardGroups);
		assertEquals(Arrays.asList("s1:new1", "s1:new2a", "s1:new2b", "s1:new2c"), labels(replacedItems));
		assertEquals(Arrays.asList(
				"syncCard:10,1,2->1",
				"changed:1,1",
				"removed:2,1",
				"syncCard:20,3,1->3",
				"changed:3,1",
				"inserted:4,2"
		), trace);
	}

	@Test
	public void multiRangeZeroSizeReplacementAdvancesCursorWithoutSkippingNextElement(){
		ArrayList<StatusDisplayItem> displayItems=new ArrayList<>(Arrays.asList(
				item("s1", "old1"),
				item("other", "mid"),
				item("s1", "old2")
		));
		RecordingNotifier notifier=new RecordingNotifier();

		boolean matched=BaseStatusListFragment.rebindDisplayItemsForParent(
				displayItems,
				"s1",
				Collections::emptyList,
				true,
				null,
				null,
				null,
				notifier
		);

		assertTrue(matched);
		assertEquals(Collections.singletonList("other:mid"), labels(displayItems));
		assertEquals(Arrays.asList(
				"changed:0,0",
				"removed:0,1",
				"changed:1,0",
				"removed:1,1"
		), notifier.events);
	}
}
