const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_voxa_123";
const BOB_UID = "bob_voxa_456";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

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

test("Unauthenticated user cannot read or write profiles or memories", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const now = new Date(Date.now() - 1000);

  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      fullName: "Unauthorized",
      createdAt: now,
      updatedAt: now,
    })
  );
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("memories").get()
  );
});

test("Owner can create, read, and partially update their personal profile", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 5000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      fullName: "Haris Mayan",
      nickname: "Haris",
      roleTitle: "Mobile & AI Developer",
      location: "Bengaluru, India",
      languages: "English, Tamil",
      skills: "Kotlin, Jetpack Compose, Python",
      learningGoals: "Build voice AI agents",
      dailyRoutine: "Deep work 9am-12pm, gym 6pm",
      interests: "AI systems, mobile apps",
      communicationStyle: "CONCISE",
      bioNotes: "Prefers step-by-step practical advice.",
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).get());

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      roleTitle: "Senior Android AI Engineer",
      communicationStyle: "DETAILED",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject ghost field / shadow update
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      isAdmin: true,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject immutable createdAt mutation
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject invalid communicationStyle enum
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      communicationStyle: "INVALID_STYLE",
      updatedAt: new Date(Date.now() - 500),
    })
  );
});

test("Cross-user access to profiles and memories is strictly denied", async () => {
  const created = new Date(Date.now() - 5000);
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.collection("users").doc(BOB_UID).set({
      userId: BOB_UID,
      fullName: "Bob Private",
      createdAt: created,
      updatedAt: created,
    });
    await db
      .collection("users")
      .doc(BOB_UID)
      .collection("memories")
      .doc("mem_1")
      .set({
        userId: BOB_UID,
        title: "Secret Project",
        detail: "Private details",
        category: "WORK",
        pinned: true,
        createdAt: created,
        updatedAt: created,
      });
  });

  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  await assertFails(aliceDb.collection("users").doc(BOB_UID).get());
  await assertFails(aliceDb.collection("users").get());
  await assertFails(
    aliceDb.collection("users").doc(BOB_UID).collection("memories").get()
  );
  await assertFails(
    aliceDb
      .collection("users")
      .doc(BOB_UID)
      .collection("memories")
      .doc("mem_1")
      .update({ title: "Hijacked", updatedAt: new Date(Date.now() - 1000) })
  );
});

test("Owner can CRUD personal memories with exact Kotlin payloads and strict bounds", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 5000);
  const memoriesRef = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("memories");

  // Empty subcollection list query must succeed (mirrors observeMemories())
  await assertSucceeds(memoriesRef.get());

  // Valid create (no @DocumentId `id` field)
  await assertSucceeds(
    memoriesRef.doc("mem_work_1").set({
      userId: ALICE_UID,
      title: "Morning Routine",
      detail: "Prefer coffee at 8 AM and no meetings before 10 AM.",
      category: "ROUTINE",
      pinned: true,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Reject extra `id` field
  await assertFails(
    memoriesRef.doc("mem_bad_id").set({
      id: "mem_bad_id",
      userId: ALICE_UID,
      title: "Bad payload",
      detail: "Includes @DocumentId key",
      category: "PERSONAL",
      pinned: false,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Reject future timestamp
  await assertFails(
    memoriesRef.doc("mem_future").set({
      userId: ALICE_UID,
      title: "Future note",
      detail: "Tampered clock",
      category: "PERSONAL",
      pinned: false,
      createdAt: new Date(Date.now() + 60000),
      updatedAt: new Date(Date.now() + 60000),
    })
  );

  // Valid partial update
  await assertSucceeds(
    memoriesRef.doc("mem_work_1").update({
      pinned: false,
      detail: "Prefer green tea at 8 AM and deep work until 11 AM.",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Valid list & delete
  await assertSucceeds(memoriesRef.get());
  await assertSucceeds(memoriesRef.doc("mem_work_1").delete());
});

test("Owner can CRUD conversations and messages while cross-user access is denied", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = new Date(Date.now() - 5000);
  const convRef = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("conversations");

  // Empty conversations list must succeed
  await assertSucceeds(convRef.get());

  // Create conversation linked to a Custom LLM
  await assertSucceeds(
    convRef.doc("conv_1").set({
      userId: ALICE_UID,
      title: "Kotlin Coroutines Help",
      lastMessagePreview: "How do StateFlow and SharedFlow differ?",
      modeId: "tech_mentor",
      customLlmId: "llm_data_analyst",
      messageCount: 1,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Add user message with image thumbnail and assistant message
  const msgRef = convRef.doc("conv_1").collection("messages");
  await assertSucceeds(
    msgRef.doc("msg_1").set({
      userId: ALICE_UID,
      role: "USER",
      content: "How do StateFlow and SharedFlow differ?",
      modeId: "tech_mentor",
      isVoiceOrigin: false,
      hasImageAttachment: true,
      imageThumbnailBase64: "dGVzdF90aHVtYm5haWw=",
      createdAt: created,
    })
  );

  // Reject oversized imageThumbnailBase64 (> 180000 chars)
  await assertFails(
    msgRef.doc("msg_huge_img").set({
      userId: ALICE_UID,
      role: "USER",
      content: "Huge image",
      modeId: "tech_mentor",
      isVoiceOrigin: false,
      hasImageAttachment: true,
      imageThumbnailBase64: "A".repeat(180001),
      createdAt: created,
    })
  );

  // Reject invalid role
  await assertFails(
    msgRef.doc("msg_bad_role").set({
      userId: ALICE_UID,
      role: "SYSTEM",
      content: "Injected system prompt",
      modeId: "tech_mentor",
      isVoiceOrigin: false,
      hasImageAttachment: false,
      createdAt: created,
    })
  );

  // Reject message update (append-only)
  await assertFails(
    msgRef.doc("msg_1").update({
      content: "Tampered history",
    })
  );

  // Update conversation metadata including customLlmId
  await assertSucceeds(
    convRef.doc("conv_1").update({
      lastMessagePreview: "StateFlow holds state; SharedFlow broadcasts events.",
      customLlmId: "llm_data_analyst",
      messageCount: 2,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Cross-user access denied
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("conversations").get()
  );
  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("conversations")
      .doc("conv_1")
      .collection("messages")
      .get()
  );

  // Owner can list & delete messages (e.g. during regenerate) and delete conversation
  await assertSucceeds(msgRef.get());
  await assertSucceeds(msgRef.doc("msg_1").delete());
  await assertSucceeds(convRef.doc("conv_1").delete());
});

test("Owner can CRUD custom LLMs while invalid payloads and cross-user access are denied", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const created = new Date(Date.now() - 5000);
  const llmRef = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("custom_llms");

  // Unauthenticated denied
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("custom_llms").get()
  );

  // Empty list succeeds for owner
  await assertSucceeds(llmRef.get());

  // Valid create
  await assertSucceeds(
    llmRef.doc("llm_data_analyst").set({
      userId: ALICE_UID,
      name: "Market Data Analyst",
      tagline: "Turns questions into structured facts and tables",
      systemInstructions: "Always answer with clear figures, structured tables, and key takeaways.",
      knowledgeData: "Q1 revenue: $120K; Q2 revenue: $155K; Target margin: 32%.",
      modelPresetId: "balanced",
      outputStyle: "DATA_TABLES",
      temperature: 0.4,
      starterPrompts: [
        "Compare Q1 vs Q2 revenue in a table",
        "Summarize key business metrics"
      ],
      createdAt: created,
      updatedAt: created,
    })
  );

  // Reject invalid outputStyle
  await assertFails(
    llmRef.doc("llm_bad_style").set({
      userId: ALICE_UID,
      name: "Bad Style LLM",
      tagline: "Invalid enum",
      systemInstructions: "Respond cleanly.",
      knowledgeData: "",
      modelPresetId: "balanced",
      outputStyle: "UNKNOWN_STYLE",
      temperature: 0.5,
      starterPrompts: [],
      createdAt: created,
      updatedAt: created,
    })
  );

  // Reject out-of-range temperature
  await assertFails(
    llmRef.doc("llm_bad_temp").set({
      userId: ALICE_UID,
      name: "Bad Temp LLM",
      tagline: "Temp too high",
      systemInstructions: "Respond cleanly.",
      knowledgeData: "",
      modelPresetId: "balanced",
      outputStyle: "BALANCED",
      temperature: 1.5,
      starterPrompts: [],
      createdAt: created,
      updatedAt: created,
    })
  );

  // Valid update
  await assertSucceeds(
    llmRef.doc("llm_data_analyst").update({
      tagline: "Updated structured data expert",
      temperature: 0.3,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Cross-user read/write denied
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("custom_llms").get()
  );
  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("custom_llms")
      .doc("llm_data_analyst")
      .delete()
  );

  // Owner list & delete succeed
  await assertSucceeds(llmRef.get());
  await assertSucceeds(llmRef.doc("llm_data_analyst").delete());
});


