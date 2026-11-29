const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_123";
const BOB_UID = "bob_456";
const CHARLIE_UID = "charlie_789";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function pastDate(offsetMs = 2000) {
  return new Date(Date.now() - offsetMs);
}

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules,
      host: emulatorHost,
      port: emulatorPort,
    },
  });
});

after(async () => {
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  if (testEnv) {
    await testEnv.clearFirestore();
  }
});

test("Unauthenticated users are denied across all collections", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("web_sessions").get()
  );
  await assertFails(unauthDb.collection("rooms").get());
  await assertFails(unauthDb.collection("room_invites").doc("ABC123").get());
  await assertFails(
    unauthDb.collection("rooms").doc("room_1").collection("messages").get()
  );
});

test("UserProfile: owner CRUD succeeds; cross-user PII and shadow fields fail", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = pastDate(5000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Alice Pulse",
      email: "alice@example.com",
      statusMessage: "Ready to pulse",
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      statusMessage: "Online on Web",
      updatedAt: pastDate(1000),
    })
  );

  // Reject immutable createdAt modification
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      createdAt: pastDate(500),
      updatedAt: pastDate(500),
    })
  );

  // Reject ghost RBAC field on create
  await assertFails(
    bobDb.collection("users").doc(BOB_UID).set({
      userId: BOB_UID,
      displayName: "Bob",
      isAdmin: true,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Cross-user PII read/write denied
  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).update({
      statusMessage: "Hijacked",
      updatedAt: pastDate(500),
    })
  );
});

test("WebSessions: owner can start, list, pause/resume, and delete; cross-user denied", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = pastDate(5000);

  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("web_sessions")
      .doc("ws_1")
      .set({
        userId: ALICE_UID,
        label: "Chrome • Laptop",
        pairingCode: "PLS-7F3A",
        webUrl: "https://pulsechat.web.app/sync?session=PLS-7F3A",
        status: "ACTIVE",
        createdAt: created,
        updatedAt: created,
      })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("web_sessions").get()
  );

  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("web_sessions")
      .doc("ws_1")
      .update({
        status: "PAUSED",
        updatedAt: pastDate(1000),
      })
  );

  // Immutable pairingCode cannot change
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("web_sessions")
      .doc("ws_1")
      .update({
        pairingCode: "PLS-0000",
        updatedAt: pastDate(500),
      })
  );

  // Cross-user access denied
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("web_sessions").get()
  );
  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("web_sessions")
      .doc("ws_1")
      .delete()
  );

  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("web_sessions")
      .doc("ws_1")
      .delete()
  );
});

test("Rooms & Invites: batch create, filtered list, exact invite join, and negative guards", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = pastDate(5000);

  const batch = aliceDb.batch();
  batch.set(aliceDb.collection("rooms").doc("room_1"), {
    ownerId: ALICE_UID,
    name: "Launch Pulse",
    topic: "Web sync & release chat",
    inviteCode: "X7K9P2",
    accentKey: "cyan",
    memberUids: [ALICE_UID],
    lastMessageText: "Room created • Invite code: X7K9P2",
    lastSenderName: "Alice",
    messageCount: 0,
    createdAt: created,
    updatedAt: created,
  });
  batch.set(aliceDb.collection("room_invites").doc("X7K9P2"), {
    roomId: "room_1",
    ownerId: ALICE_UID,
    roomName: "Launch Pulse",
    createdAt: created,
  });
  await assertSucceeds(batch.commit());

  // Filtered query succeeds; unfiltered list fails
  await assertSucceeds(
    aliceDb
      .collection("rooms")
      .where("memberUids", "array-contains", ALICE_UID)
      .get()
  );
  await assertFails(aliceDb.collection("rooms").get());
  await assertFails(bobDb.collection("room_invites").get());

  // Bob looks up exact invite code and joins room_1
  await assertSucceeds(bobDb.collection("room_invites").doc("X7K9P2").get());
  await assertFails(bobDb.collection("rooms").doc("room_1").get());

  await assertSucceeds(
    bobDb
      .collection("rooms")
      .doc("room_1")
      .update({
        memberUids: [ALICE_UID, BOB_UID],
        updatedAt: pastDate(1000),
      })
  );

  // Now Bob can read and list rooms containing BOB_UID
  await assertSucceeds(bobDb.collection("rooms").doc("room_1").get());
  await assertSucceeds(
    bobDb
      .collection("rooms")
      .where("memberUids", "array-contains", BOB_UID)
      .get()
  );

  // Bob cannot add Charlie or overwrite ownerId
  await assertFails(
    bobDb
      .collection("rooms")
      .doc("room_1")
      .update({
        ownerId: BOB_UID,
        updatedAt: pastDate(500),
      })
  );
});

test("Messages: denormalized memberUids list, sender edit/delete, member react/pin, non-member denied", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlieDb = testEnv.authenticatedContext(CHARLIE_UID).firestore();
  const created = pastDate(8000);

  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx
      .firestore()
      .collection("rooms")
      .doc("room_1")
      .set({
        ownerId: ALICE_UID,
        name: "Engineering",
        topic: "Live updates",
        inviteCode: "ENG420",
        accentKey: "indigo",
        memberUids: [ALICE_UID, BOB_UID],
        lastMessageText: "",
        lastSenderName: "Alice",
        messageCount: 0,
        createdAt: created,
        updatedAt: created,
      });
  });

  // Alice sends a message with denormalized memberUids (NO @DocumentId `id` key)
  await assertSucceeds(
    aliceDb
      .collection("rooms")
      .doc("room_1")
      .collection("messages")
      .doc("msg_1")
      .set({
        senderId: ALICE_UID,
        senderName: "Alice",
        text: "Hello from PulseChat!",
        kind: "TEXT",
        pinned: false,
        reactionCount: 0,
        memberUids: [ALICE_UID, BOB_UID],
        createdAt: created,
        updatedAt: created,
      })
  );

  // Reject @DocumentId `id` key in payload
  await assertFails(
    aliceDb
      .collection("rooms")
      .doc("room_1")
      .collection("messages")
      .doc("msg_2")
      .set({
        id: "msg_2",
        senderId: ALICE_UID,
        senderName: "Alice",
        text: "Should fail",
        kind: "TEXT",
        pinned: false,
        reactionCount: 0,
        memberUids: [ALICE_UID, BOB_UID],
        createdAt: created,
        updatedAt: created,
      })
  );

  // Reject future timestamp
  await assertFails(
    aliceDb
      .collection("rooms")
      .doc("room_1")
      .collection("messages")
      .doc("msg_3")
      .set({
        senderId: ALICE_UID,
        senderName: "Alice",
        text: "Future timestamp",
        kind: "TEXT",
        pinned: false,
        reactionCount: 0,
        memberUids: [ALICE_UID, BOB_UID],
        createdAt: new Date(Date.now() + 60000),
        updatedAt: new Date(Date.now() + 60000),
      })
  );

  // Bob (member) queries with memberUids filter; unfiltered fails; Charlie (non-member) fails
  await assertSucceeds(
    bobDb
      .collection("rooms")
      .doc("room_1")
      .collection("messages")
      .where("memberUids", "array-contains", BOB_UID)
      .get()
  );
  await assertFails(
    bobDb.collection("rooms").doc("room_1").collection("messages").get()
  );
  await assertFails(
    charlieDb
      .collection("rooms")
      .doc("room_1")
      .collection("messages")
      .where("memberUids", "array-contains", ALICE_UID)
      .get()
  );
  await assertFails(
    charlieDb.collection("rooms").doc("room_1").collection("messages").get()
  );
  await assertFails(
    charlieDb
      .collection("rooms")
      .doc("room_1")
      .collection("messages")
      .doc("msg_1")
      .get()
  );

  // Bob can react/pin, cannot edit Alice's text or delete Alice's message
  await assertSucceeds(
    bobDb
      .collection("rooms")
      .doc("room_1")
      .collection("messages")
      .doc("msg_1")
      .update({
        pinned: true,
        reactionCount: 1,
        updatedAt: pastDate(1000),
      })
  );
  await assertFails(
    bobDb
      .collection("rooms")
      .doc("room_1")
      .collection("messages")
      .doc("msg_1")
      .update({
        text: "Tampered",
        updatedAt: pastDate(500),
      })
  );
  await assertFails(
    bobDb
      .collection("rooms")
      .doc("room_1")
      .collection("messages")
      .doc("msg_1")
      .delete()
  );

  // Alice can delete her own message
  await assertSucceeds(
    aliceDb
      .collection("rooms")
      .doc("room_1")
      .collection("messages")
      .doc("msg_1")
      .delete()
  );
});
