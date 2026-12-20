import { Injectable, Logger, OnModuleInit } from '@nestjs/common';
import { ConfigService } from '@nestjs/config';
import {
  App,
  applicationDefault,
  cert,
  getApps,
  initializeApp,
} from 'firebase-admin/app';
import { getAuth } from 'firebase-admin/auth';
import { getMessaging, MulticastMessage } from 'firebase-admin/messaging';

export interface VerifiedFirebaseToken {
  uid: string;
  email?: string;
  emailVerified: boolean;
  name?: string;
  picture?: string;
}

@Injectable()
export class FirebaseAdminService implements OnModuleInit {
  private readonly logger = new Logger(FirebaseAdminService.name);
  private app: App | null = null;

  constructor(private readonly configService: ConfigService) {}

  onModuleInit() {
    this.initialize();
  }

  private initialize() {
    const existingApps = getApps();
    if (existingApps.length > 0) {
      this.app = existingApps[0]!;
      return;
    }

    const projectId = this.configService.get<string>('FIREBASE_PROJECT_ID')?.trim();
    const clientEmail = this.configService.get<string>('FIREBASE_CLIENT_EMAIL')?.trim();
    const rawPrivateKey = this.configService.get<string>('FIREBASE_PRIVATE_KEY') ?? '';
    const privateKey = rawPrivateKey.replace(/\\n/g, '\n').trim();
    const hasAdc = Boolean(process.env.GOOGLE_APPLICATION_CREDENTIALS);

    try {
      if (projectId && clientEmail && privateKey) {
        this.app = initializeApp({
          credential: cert({
            projectId,
            clientEmail,
            privateKey,
          }),
          projectId,
        });
        this.logger.log(`Firebase Admin initialized with service account (${projectId}).`);
      } else if (hasAdc) {
        this.app = initializeApp({
          credential: applicationDefault(),
          ...(projectId ? { projectId } : {}),
        });
        this.logger.log('Firebase Admin initialized with application default credentials.');
      } else {
        this.logger.warn(
          'Firebase Admin credentials are not configured. Set FIREBASE_PROJECT_ID, FIREBASE_CLIENT_EMAIL, and FIREBASE_PRIVATE_KEY (or GOOGLE_APPLICATION_CREDENTIALS) to enable Firebase ID token verification and FCM pushes.',
        );
      }
    } catch (err) {
      this.logger.error(
        `Failed to initialize Firebase Admin SDK: ${(err as Error).message}`,
      );
      this.app = null;
    }
  }

  isConfigured(): boolean {
    return this.app !== null;
  }

  async verifyIdToken(idToken: string): Promise<VerifiedFirebaseToken | null> {
    if (!this.app) {
      return null;
    }
    try {
      const decoded = await getAuth(this.app).verifyIdToken(idToken, true);
      return {
        uid: decoded.uid,
        email: decoded.email,
        emailVerified: Boolean(decoded.email_verified),
        name: typeof decoded.name === 'string' ? decoded.name : undefined,
        picture: typeof decoded.picture === 'string' ? decoded.picture : undefined,
      };
    } catch (err) {
      this.logger.debug(`Firebase ID token rejected: ${(err as Error).message}`);
      return null;
    }
  }

  async deleteFirebaseUser(uid: string): Promise<void> {
    if (!this.app) return;
    try {
      await getAuth(this.app).deleteUser(uid);
    } catch (err) {
      this.logger.warn(`Failed to delete Firebase user ${uid}: ${(err as Error).message}`);
    }
  }

  async sendMulticastPush(params: {
    tokens: string[];
    title: string;
    body: string;
    channelId: string;
    data: Record<string, string>;
    highPriority?: boolean;
  }): Promise<{ successCount: number; invalidTokens: string[] }> {
    const uniqueTokens = Array.from(new Set(params.tokens.filter(Boolean)));
    if (!this.app || uniqueTokens.length === 0) {
      return { successCount: 0, invalidTokens: [] };
    }

    const message: MulticastMessage = {
      tokens: uniqueTokens,
      notification: {
        title: params.title,
        body: params.body,
      },
      data: params.data,
      android: {
        priority: params.highPriority ? 'high' : 'normal',
        notification: {
          channelId: params.channelId,
          sound: 'default',
        },
      },
    };

    try {
      const response = await getMessaging(this.app).sendEachForMulticast(message);
      const invalidTokens: string[] = [];
      response.responses.forEach((resp, idx) => {
        if (!resp.success) {
          const code = resp.error?.code ?? '';
          if (
            code === 'messaging/registration-token-not-registered' ||
            code === 'messaging/invalid-registration-token'
          ) {
            invalidTokens.push(uniqueTokens[idx]);
          }
        }
      });
      return { successCount: response.successCount, invalidTokens };
    } catch (err) {
      this.logger.error(`FCM sendEachForMulticast failed: ${(err as Error).message}`);
      return { successCount: 0, invalidTokens: [] };
    }
  }
}
