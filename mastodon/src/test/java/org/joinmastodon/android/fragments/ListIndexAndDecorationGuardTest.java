package org.joinmastodon.android.fragments;

import org.joinmastodon.android.fragments.BaseNotificationsListFragment.NotificationIndex;
import org.joinmastodon.android.fragments.ConversationsListFragment.ConversationIndex;
import org.joinmastodon.android.model.Account;
import org.joinmastodon.android.model.Conversation;
import org.joinmastodon.android.model.NotificationGroup;
import org.joinmastodon.android.model.Status;
import org.joinmastodon.android.model.viewmodel.NotificationViewModel;
import org.joinmastodon.android.ui.ConversationChain;
import org.joinmastodon.android.utils.ObjectIdComparator;
import org.junit.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class ListIndexAndDecorationGuardTest{

	private static NotificationViewModel fakeNotification(String groupKey, String pageMaxId){
		NotificationViewModel nvm=new NotificationViewModel();
		nvm.notification=new NotificationGroup();
		nvm.notification.groupKey=groupKey;
		nvm.notification.pageMaxId=pageMaxId;
		nvm.accounts=Collections.emptyList();
		return nvm;
	}

	private static NotificationViewModel linearNotificationLookup(List<NotificationViewModel> data, String id){
		if(id==null)
			return null;
		for(NotificationViewModel n:data){
			if(n!=null && n.notification!=null && id.equals(n.getID()))
				return n;
		}
		return null;
	}

	private static Conversation fakeConversation(String id, boolean unread){
		Conversation c=new Conversation();
		c.id=id;
		c.unread=unread;
		c.accounts=Collections.emptyList();
		return c;
	}

	private static Conversation linearConversationLookup(List<Conversation> data, String id){
		if(id==null)
			return null;
		for(Conversation c:data){
			if(c!=null && id.equals(c.getID()))
				return c;
		}
		return null;
	}

	private static Account fakeAccount(String id, String username){
		Account a=new Account();
		a.id=id;
		a.username=username;
		a.acct=username;
		a.displayName=username;
		return a;
	}

	private static Status fakeStatus(String id, String inReplyToId, Account author){
		Status s=Status.ofFake(id, "post "+id, Instant.now());
		s.inReplyToId=inReplyToId;
		s.account=author;
		return s;
	}

	private static ConversationChain buildChainOfLength(int chainLength, int offChainReplies){
		Account author=fakeAccount("author1", "alice");
		Account other=fakeAccount("author2", "bob");
		List<Status> fetched=new ArrayList<>(chainLength+offChainReplies);
		Status prev=null;
		Status focused=null;
		for(int i=0; i<chainLength; i++){
			String id=String.valueOf(1000+i);
			Status s=fakeStatus(id, prev==null ? null : prev.id, author);
			fetched.add(s);
			if(i==chainLength/2)
				focused=s;
			prev=s;
		}
		for(int i=0; i<offChainReplies; i++){
			String id=String.valueOf(9000+i);
			Status parent=fetched.get(i%chainLength);
			fetched.add(fakeStatus(id, parent.id, other));
		}
		return ConversationChain.build(fetched, focused);
	}

	// ---- BaseNotificationsListFragment.NotificationIndex ----

	@Test
	public void notificationIndexMatchesLinearFirstMatchAcrossAppendPrependRemoveClear(){
		List<NotificationViewModel> data=new ArrayList<>();
		NotificationIndex index=new NotificationIndex();

		NotificationViewModel n1=fakeNotification("k1", "100");
		NotificationViewModel n2=fakeNotification("k2", "200");
		NotificationViewModel n2Dup=fakeNotification("k2", "201");
		List<NotificationViewModel> firstBatch=List.of(n1, n2, n2Dup);
		data.addAll(firstBatch);
		index.appendAll(firstBatch);

		assertEquals(2, index.size());
		assertSame(linearNotificationLookup(data, "k1"), index.get("k1"));
		assertSame(n2, index.get("k2"));
		assertSame(linearNotificationLookup(data, "k2"), index.get("k2"));
		assertNull(index.get("missing"));
		assertNull(index.get(null));

		// Prepending a duplicate ID must win as the new first match in data
		NotificationViewModel n2Front=fakeNotification("k2", "202");
		NotificationViewModel n0=fakeNotification("k0", "050");
		List<NotificationViewModel> prepended=List.of(n0, n2Front);
		data.addAll(0, prepended);
		index.prependAll(prepended);

		assertEquals(3, index.size());
		assertSame(n0, index.get("k0"));
		assertSame(n2Front, index.get("k2"));
		assertSame(linearNotificationLookup(data, "k2"), index.get("k2"));

		// Removing the front duplicate promotes the next match in data (n2)
		assertTrue(data.remove(n2Front));
		index.remove(n2Front, data);
		assertSame(n2, index.get("k2"));
		assertSame(linearNotificationLookup(data, "k2"), index.get("k2"));

		// Removing a non-first duplicate leaves the first match intact
		assertTrue(data.remove(n2Dup));
		index.remove(n2Dup, data);
		assertSame(n2, index.get("k2"));

		// Removing the last instance of k2 removes it completely without leaking
		assertTrue(data.remove(n2));
		index.remove(n2, data);
		assertNull(index.get("k2"));
		assertNull(linearNotificationLookup(data, "k2"));

		// Clear empties the index
		data.clear();
		index.clear();
		assertEquals(0, index.size());
		assertNull(index.get("k1"));
		assertNull(index.get("k0"));
	}

	@Test
	public void notificationIndexUnreadHighlightMatchesLinearBaseline(){
		int count=200;
		List<NotificationViewModel> data=new ArrayList<>(count);
		NotificationIndex index=new NotificationIndex();
		for(int i=0; i<count; i++){
			data.add(fakeNotification("ntf-"+i, String.valueOf(10000+i)));
		}
		index.appendAll(data);

		String unreadMarker="10150";
		for(int i=0; i<count; i++){
			String id="ntf-"+i;
			NotificationViewModel linear=linearNotificationLookup(data, id);
			NotificationViewModel indexed=index.get(id);
			assertSame(linear, indexed);
			boolean linearUnread=ObjectIdComparator.INSTANCE.compare(linear.notification.pageMaxId, unreadMarker)>0;
			boolean indexedUnread=ObjectIdComparator.INSTANCE.compare(indexed.notification.pageMaxId, unreadMarker)>0;
			assertEquals("Unread highlight mismatch at "+i, linearUnread, indexedUnread);
		}
	}

	// ---- ConversationsListFragment.ConversationIndex ----

	@Test
	public void conversationIndexSynchronizesLookupsAndUnreadState(){
		List<Conversation> data=new ArrayList<>();
		ConversationIndex index=new ConversationIndex();

		assertFalse(index.hasUnread());
		assertEquals(0, index.unreadCount());

		Conversation read1=fakeConversation("c1", false);
		Conversation read2=fakeConversation("c2", false);
		List<Conversation> allRead=List.of(read1, read2);
		data.addAll(allRead);
		index.appendAll(allRead);

		assertEquals(2, index.size());
		assertFalse("All-read list must report hasUnread=false for early exit", index.hasUnread());
		assertSame(read1, index.get("c1"));
		assertSame(read2, index.get("c2"));
		assertNull(index.get(null));
		assertNull(index.get("missing"));

		// Appending unread conversations flips hasUnread to true
		Conversation unread1=fakeConversation("c3", true);
		Conversation unread2=fakeConversation("c4", true);
		List<Conversation> unreadBatch=List.of(unread1, unread2);
		data.addAll(unreadBatch);
		index.appendAll(unreadBatch);

		assertTrue(index.hasUnread());
		assertEquals(2, index.unreadCount());

		// Marking one read decrements unread count but keeps hasUnread=true
		unread1.unread=false;
		index.markRead(unread1);
		assertTrue(index.hasUnread());
		assertEquals(1, index.unreadCount());

		// Idempotent second markRead does not corrupt state
		index.markRead(unread1);
		assertTrue(index.hasUnread());
		assertEquals(1, index.unreadCount());

		// Removing the last unread conversation flips hasUnread back to false
		assertTrue(data.remove(unread2));
		index.remove(unread2, data);
		assertNull(index.get("c4"));
		assertFalse(index.hasUnread());
		assertEquals(0, index.unreadCount());

		// Prepending an unread duplicate replaces the active entry and restores unread state
		Conversation c1Unread=fakeConversation("c1", true);
		data.add(0, c1Unread);
		index.prependAll(List.of(c1Unread));
		assertSame(c1Unread, index.get("c1"));
		assertTrue(index.hasUnread());
		assertEquals(1, index.unreadCount());

		// Removing the prepended unread duplicate promotes read1 and clears unread state
		assertTrue(data.remove(c1Unread));
		index.remove(c1Unread, data);
		assertSame(read1, index.get("c1"));
		assertFalse(index.hasUnread());

		// Clear resets both lookup map and unread set
		data.clear();
		index.clear();
		assertEquals(0, index.size());
		assertFalse(index.hasUnread());
		assertNull(index.get("c1"));
	}

	@Test
	public void conversationsDecorationEarlyExitSkipsChildIterationWhenAllRead(){
		List<Conversation> data=new ArrayList<>();
		ConversationIndex index=new ConversationIndex();
		for(int i=0; i<200; i++){
			data.add(fakeConversation("c"+i, false));
		}
		index.appendAll(data);

		List<String> visibleChildIDs=List.of("c180", "c180", "c181", "c181", "c182", "c182");
		AtomicInteger inspectedChildren=new AtomicInteger();

		// Mirror ConversationsListFragment's ItemDecoration.onDraw early-exit guard
		if(index.hasUnread()){
			for(String childID:visibleChildIDs){
				inspectedChildren.incrementAndGet();
				index.get(childID);
			}
		}
		assertEquals("All-read list must exit onDraw without iterating children", 0, inspectedChildren.get());

		// Adding one unread conversation enables the draw pass
		Conversation unread=fakeConversation("c200", true);
		data.add(unread);
		index.appendAll(List.of(unread));
		if(index.hasUnread()){
			for(String childID:visibleChildIDs){
				inspectedChildren.incrementAndGet();
				index.get(childID);
			}
		}
		assertEquals(visibleChildIDs.size(), inspectedChildren.get());
	}

	// ---- ConversationChain & ThreadFragment Unroll guard ----

	@Test
	public void conversationChainIndexOfMatchesExactPositionsAndHandlesMissingOrNull(){
		ConversationChain chain=buildChainOfLength(50, 20);
		assertTrue(chain.eligible);
		assertEquals(50, chain.chain.size());

		for(int i=0; i<50; i++){
			assertEquals(i, chain.indexOf(chain.chain.get(i).id));
		}
		// Off-chain reply, unknown ID, and null must return -1
		assertEquals(-1, chain.indexOf("9000"));
		assertEquals(-1, chain.indexOf("nonexistent"));
		assertEquals(-1, chain.indexOf(null));
	}

	@Test
	public void unrollGutterGuardExitsImmediatelyWhenFullWidthPostsEnabled(){
		ConversationChain eligibleChain=buildChainOfLength(10, 2);
		ConversationChain ineligibleChain=buildChainOfLength(2, 0);
		assertTrue(eligibleChain.eligible);
		assertFalse(ineligibleChain.eligible);

		assertTrue(ThreadFragment.shouldDrawUnrollGutter(true, eligibleChain, false));
		assertFalse("fullWidthPosts=true must exit early", ThreadFragment.shouldDrawUnrollGutter(true, eligibleChain, true));
		assertFalse(ThreadFragment.shouldDrawUnrollGutter(false, eligibleChain, false));
		assertFalse(ThreadFragment.shouldDrawUnrollGutter(true, null, false));
		assertFalse(ThreadFragment.shouldDrawUnrollGutter(true, ineligibleChain, false));
	}

	// ---- Benchmarks ----

	@Test
	public void benchmarkNotificationAndConversationIndexesBeatLinearBaselineOn200Items(){
		int listSize=200;
		List<NotificationViewModel> notifications=new ArrayList<>(listSize);
		NotificationIndex notificationIndex=new NotificationIndex();
		List<Conversation> conversations=new ArrayList<>(listSize);
		ConversationIndex conversationIndex=new ConversationIndex();
		for(int i=0; i<listSize; i++){
			notifications.add(fakeNotification("ntf-"+i, String.valueOf(1000+i)));
			conversations.add(fakeConversation("conv-"+i, i>=listSize-10));
		}
		notificationIndex.appendAll(notifications);
		conversationIndex.appendAll(conversations);

		// Simulate 24 visible child rows scrolled deep into the 200-item list
		String[] visibleNtfIDs=new String[24];
		String[] visibleConvIDs=new String[24];
		for(int i=0; i<visibleNtfIDs.length; i++){
			int idx=170+(i/3);
			visibleNtfIDs[i]="ntf-"+idx;
			visibleConvIDs[i]="conv-"+idx;
		}

		// Warmup JIT
		int sink=0;
		for(int w=0; w<2000; w++){
			for(String id:visibleNtfIDs){
				if(linearNotificationLookup(notifications, id)!=null) sink++;
				if(notificationIndex.get(id)!=null) sink++;
			}
			for(String id:visibleConvIDs){
				if(linearConversationLookup(conversations, id)!=null) sink++;
				if(conversationIndex.get(id)!=null) sink++;
			}
		}

		int frames=5000;

		long linearNtfStart=System.nanoTime();
		for(int f=0; f<frames; f++){
			for(String id:visibleNtfIDs){
				if(linearNotificationLookup(notifications, id)!=null) sink++;
			}
		}
		long linearNtfNs=System.nanoTime()-linearNtfStart;

		long indexedNtfStart=System.nanoTime();
		for(int f=0; f<frames; f++){
			for(String id:visibleNtfIDs){
				if(notificationIndex.get(id)!=null) sink++;
			}
		}
		long indexedNtfNs=System.nanoTime()-indexedNtfStart;

		long linearConvStart=System.nanoTime();
		for(int f=0; f<frames; f++){
			for(String id:visibleConvIDs){
				if(linearConversationLookup(conversations, id)!=null) sink++;
			}
		}
		long linearConvNs=System.nanoTime()-linearConvStart;

		long indexedConvStart=System.nanoTime();
		for(int f=0; f<frames; f++){
			for(String id:visibleConvIDs){
				if(conversationIndex.get(id)!=null) sink++;
			}
		}
		long indexedConvNs=System.nanoTime()-indexedConvStart;

		assertTrue("Prevent dead-code elimination", sink>0);
		assertTrue("Expected NotificationIndex ("+indexedNtfNs+" ns) to be faster than linear scan ("+linearNtfNs+" ns)",
				indexedNtfNs<linearNtfNs);
		assertTrue("Expected ConversationIndex ("+indexedConvNs+" ns) to be faster than linear scan ("+linearConvNs+" ns)",
				indexedConvNs<linearConvNs);
	}

	@Test
	public void benchmarkConversationChainIndexOfBeatsLinearBaselineOn50PostChain(){
		int chainLength=50;
		ConversationChain chain=buildChainOfLength(chainLength, 10);
		List<String> linearChainIDs=new ArrayList<>(chainLength);
		for(Status s:chain.chain){
			linearChainIDs.add(s.id);
		}

		// Simulate 24 visible child rows near the end of the 50-post chain
		String[] visibleIDs=new String[24];
		for(int i=0; i<visibleIDs.length; i++){
			visibleIDs[i]=linearChainIDs.get(38+(i/3));
		}

		// Warmup JIT
		int sink=0;
		for(int w=0; w<2000; w++){
			for(String id:visibleIDs){
				sink+=linearChainIDs.indexOf(id);
				sink+=chain.indexOf(id);
			}
		}

		int frames=10000;

		long linearStart=System.nanoTime();
		for(int f=0; f<frames; f++){
			for(String id:visibleIDs){
				sink+=linearChainIDs.indexOf(id);
			}
		}
		long linearNs=System.nanoTime()-linearStart;

		long indexedStart=System.nanoTime();
		for(int f=0; f<frames; f++){
			for(String id:visibleIDs){
				sink+=chain.indexOf(id);
			}
		}
		long indexedNs=System.nanoTime()-indexedStart;

		assertTrue("Prevent dead-code elimination", sink>0);
		assertTrue("Expected ConversationChain.indexOf ("+indexedNs+" ns) to be faster than linear List.indexOf ("+linearNs+" ns)",
				indexedNs<linearNs);
	}
}
