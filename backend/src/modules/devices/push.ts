export interface PushNotification {
  title: string;
  body: string;
  /** Free-form string map delivered with the notification (FCM `data`). */
  data?: Record<string, string>;
}

/**
 * Delivers push notifications to registered devices. Nothing calls this yet.
 * TODO(push): add an FCM implementation (firebase-admin) once a Firebase project exists, and
 * prune tokens FCM reports as unregistered.
 */
export interface PushSender {
  send(fcmTokens: string[], notification: PushNotification): Promise<void>;
}

/** Default: logs instead of sending. */
export class LogPushSender implements PushSender {
  constructor(private readonly log: { info: (obj: object, msg: string) => void }) {}

  async send(fcmTokens: string[], notification: PushNotification): Promise<void> {
    this.log.info({ devices: fcmTokens.length, title: notification.title }, '[push] would send (no-op sender)');
  }
}
