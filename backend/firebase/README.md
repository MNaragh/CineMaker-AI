# CineMaker AI — advertising backend (Firebase)

This folder contains the security baseline for the shared advertising workflow.
It is not a live backend until these rules are deployed to a Firebase project and
the Android app is configured with that project's Android app credentials.

## Intended workflow

1. An advertiser submits an ad order with a title, description, image, optional
   destination URL, and a 12/24/36-hour duration.
2. The app reads the current public tariff and payment instructions from
   `publicSettings/advertising`.
3. The advertiser transfers the displayed amount outside the app and uploads a
   receipt. The order remains `PENDING_REVIEW`.
4. An administrator checks the actual bank transaction independently. A receipt
   image alone is not proof of payment.
5. Only an authenticated administrator approves or rejects the order.
6. On approval, the administrator publishes an `ads/{adId}` document with
   `status: "ACTIVE"`, a server-generated `startsAt`, and `expiresAt`.
   Public queries must filter to active ads whose `expiresAt` is in the future.

## Firestore document shapes

### publicSettings/advertising

```json
{
  "currency": "TOMAN",
  "price12h": 0,
  "price24h": 0,
  "price36h": 0,
  "cardNumber": "",
  "cardHolder": "",
  "updatedAt": "server timestamp"
}
```

Zero prices and empty payment details are deliberate placeholders. Do not publish
until the owner enters verified details in the admin workflow.

### adOrders/{orderId}

Fields: `ownerUid`, `title`, `description`, `imagePath`, optional
`targetUrl`, `durationHours` (12, 24, or 36), `quotedPriceToman`,
`currency: "TOMAN"`, `status: "PENDING_REVIEW"`, `createdAt`, and
optional `receiptPath`. Admin-only review fields may include `reviewedAt`,
`reviewedBy`, and `rejectionReason`.

### ads/{adId}

Fields: `title`, `description`, `imagePath`, optional `targetUrl`,
`status: "ACTIVE"`, `startsAt`, `expiresAt`, `durationHours`,
`orderId`, and `createdAt`.

## Security requirements

- Deploy `firestore.rules` and `storage.rules` before enabling client access.
- Set the Firebase Auth custom claim `admin: true` only from a trusted
  Firebase Admin SDK environment. Never let the Android client write its own
  admin role or claim.
- Never put service-account JSON, private keys, bank credentials, or other
  secrets in the APK or Git repository.
- Receipt images are private under `receipts/{uid}/...`; do not create public
  download links for them.
- The Firestore rules intentionally prevent advertisers from approving orders
  or writing published ads.
- The displayed card number and tariff must be entered and maintained by the
  owner. Verify every transfer in the bank account before approval.

## Deployment checklist

1. Create a Firebase project and register Android package
   `com.cinemaker.ai`.
2. Enable Firebase Authentication (start with Email/Password) and create the
   owner's administrator account.
3. Enable Cloud Firestore and Storage.
4. Deploy the two rules files from this folder.
5. Set the owner's `admin: true` custom claim using a trusted Admin SDK
   environment; do not do this from the app.
6. Create `publicSettings/advertising` with the placeholder fields above.
7. Add the Firebase Android configuration file
   `app/google-services.json` locally. Do not commit it unless its contents
   have been reviewed for the project's configuration and policy.
8. Configure Firebase SDK dependencies and implement the authenticated
   advertiser/admin screens before announcing the feature as operational.

## Current implementation status

These files establish a security baseline and data contract only. The current
Android app does not yet include Firebase SDK wiring, sign-in, ad submission,
receipt upload, admin review UI, or public ad feed. The advertising service is
not live until those pieces are implemented, deployed, and tested with two
separate accounts/devices.
