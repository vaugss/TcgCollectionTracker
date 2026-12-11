// Runs with: npm test (starts the Firestore emulator, then node --test).
import { readFileSync } from "node:fs";
import { after, before, beforeEach, test } from "node:test";
import { assertFails, assertSucceeds, initializeTestEnvironment } from "@firebase/rules-unit-testing";
import { doc, setDoc, getDoc, deleteDoc, serverTimestamp } from "firebase/firestore";

let env;
before(async () => {
  env = await initializeTestEnvironment({
    projectId: "demo-tcg",
    firestore: { rules: readFileSync(new URL("../firestore.rules", import.meta.url), "utf8"), host: "127.0.0.1", port: 8080 },
  });
});
after(() => env.cleanup());
beforeEach(() => env.clearFirestore());

const alice = () => env.authenticatedContext("alice").firestore();
const bob = () => env.authenticatedContext("bob").firestore();
const nobody = () => env.unauthenticatedContext().firestore();

const profile = (o = {}) => ({ name: "Ana", surname: "Silva", birthdate: "1990-05-01", country: "BR", email: "a@b.co", createdAt: serverTimestamp(), updatedAt: serverTimestamp(), ...o });
const collection = (o = {}) => ({ name: "Binder", game: "MTG", createdAt: 1, updatedAt: 1, deleted: false, ...o });
const entry = (o = {}) => ({
  printingId: "p1", language: "EN", condition: "NEAR_MINT", finish: "NONFOIL", quantity: 1,
  addedAt: 1, updatedAt: 1, cardJson: "{}", cardName: "Sol Ring", deleted: false, ...o,
});
const C = "users/alice/collections/c1";
const E = `${C}/entries/e1`;

test("owners reach only their own data", async () => {
  await assertSucceeds(setDoc(doc(alice(), C), collection()));
  await assertSucceeds(getDoc(doc(alice(), C)));
  await assertFails(getDoc(doc(bob(), C)));
  await assertFails(setDoc(doc(bob(), C), collection()));
  await assertFails(getDoc(doc(nobody(), C)));
  await assertFails(setDoc(doc(alice(), "other/x"), { a: 1 }));
});

test("profile fields are checked", async () => {
  await assertSucceeds(setDoc(doc(alice(), "users/alice"), profile()));
  await assertSucceeds(setDoc(doc(alice(), "users/alice"), profile({ birthdate: null, country: null })));
  await assertFails(setDoc(doc(alice(), "users/alice"), profile({ name: "n".repeat(51) })));
  await assertFails(setDoc(doc(alice(), "users/alice"), profile({ country: "Brazil" })));
  await assertFails(setDoc(doc(alice(), "users/alice"), profile({ admin: true })));
});

test("collections: name up to 60, known games, app-style ids", async () => {
  await assertSucceeds(setDoc(doc(alice(), C), collection({ name: "n".repeat(60) })));
  await assertFails(setDoc(doc(alice(), C), collection({ name: "n".repeat(61) })));
  await assertFails(setDoc(doc(alice(), C), collection({ name: "" })));
  await assertFails(setDoc(doc(alice(), C), collection({ game: "YUGIOH" })));
  await assertFails(setDoc(doc(alice(), C), collection({ extra: 1 })));
  await assertFails(setDoc(doc(alice(), "users/alice/collections/bad id!"), collection()));
});

test("entries: any number of copies from 1, known values, sizes", async () => {
  await assertSucceeds(setDoc(doc(alice(), E), entry({ quantity: 50000 })));
  await assertSucceeds(setDoc(doc(alice(), E), entry({ quantity: 2147483647 })));
  await assertFails(setDoc(doc(alice(), E), entry({ quantity: 2147483648 })));
  await assertFails(setDoc(doc(alice(), E), entry({ quantity: 0 })));
  await assertFails(setDoc(doc(alice(), E), entry({ quantity: 1.5 })));
  await assertFails(setDoc(doc(alice(), E), entry({ finish: "SHINY" })));
  await assertFails(setDoc(doc(alice(), E), entry({ cardName: "n".repeat(201) })));
  await assertFails(setDoc(doc(alice(), E), entry({ cardJson: "x".repeat(65537) })));
});

test("deletion marks are allowed and records can be deleted", async () => {
  await assertSucceeds(setDoc(doc(alice(), E), entry()));
  await assertSucceeds(setDoc(doc(alice(), E), { deleted: true, updatedAt: 2 }, { merge: true }));
  await assertSucceeds(setDoc(doc(alice(), C), { deleted: true, updatedAt: 2 }));
  await assertSucceeds(deleteDoc(doc(alice(), E)));
  await assertFails(deleteDoc(doc(bob(), C)));
});
