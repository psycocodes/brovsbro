/** Delivers login codes. Swap the implementation (SES, Resend, ...) without touching auth. */
export interface EmailSender {
  sendLoginCode(to: string, code: string): Promise<void>;
}

interface LogLike {
  info(obj: object, msg: string): void;
}

/** Dev implementation: prints the code to the server log instead of sending mail. */
export class ConsoleEmailSender implements EmailSender {
  constructor(private readonly log: LogLike) {}

  async sendLoginCode(to: string, code: string): Promise<void> {
    this.log.info({ to, code }, `[dev email] login code for ${to}: ${code}`);
  }
}

/** Test double that records what would have been sent. */
export class MemoryEmailSender implements EmailSender {
  readonly sent: { to: string; code: string }[] = [];

  async sendLoginCode(to: string, code: string): Promise<void> {
    this.sent.push({ to, code });
  }

  lastCodeFor(email: string): string | undefined {
    return this.sent.findLast((m) => m.to === email)?.code;
  }
}
