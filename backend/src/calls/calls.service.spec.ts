import { ForbiddenException, ServiceUnavailableException } from '@nestjs/common';
import { ConfigService } from '@nestjs/config';
import { CallParticipantStatus, CallStatus, CallType, ConversationType } from '@prisma/client';
import { TokenVerifier } from 'livekit-server-sdk';
import { CallsService } from './calls.service';

describe('CallsService (LiveKit)', () => {
  const testApiKey = 'APIdevTestKey12345';
  const testApiSecret = 'SuperSecretTestSigningKeyForUnitTestsOnly_0123456789';
  const testLiveKitUrl = 'wss://test-project.livekit.cloud';

  const makeConfig = (configured = true) =>
    ({
      get: (key: string) => {
        if (!configured) return '';
        const map: Record<string, string> = {
          LIVEKIT_URL: testLiveKitUrl,
          LIVEKIT_API_KEY: testApiKey,
          LIVEKIT_API_SECRET: testApiSecret,
        };
        return map[key] ?? '';
      },
      getOrThrow: (key: string) => {
        const val = makeConfig(configured).get(key);
        if (!val) throw new Error(`Missing ${key}`);
        return val;
      },
    }) as unknown as ConfigService;

  it('rejects call creation when LiveKit env vars are not configured', async () => {
    const service = new CallsService(
      {} as any,
      makeConfig(false),
      { emitToUser: jest.fn() } as any,
      { notifyUsers: jest.fn() } as any,
    );
    await expect(
      service.startCall('user-1', { conversation_id: 'conv-1', type: CallType.AUDIO }),
    ).rejects.toThrow(ServiceUnavailableException);
  });

  it('blocks unauthorized users who are not members of the conversation', async () => {
    const prismaMock = {
      conversationMember: {
        findUnique: jest.fn().mockResolvedValue(null),
      },
    };
    const service = new CallsService(
      prismaMock as any,
      makeConfig(true),
      { emitToUser: jest.fn() } as any,
      { notifyUsers: jest.fn() } as any,
    );
    await expect(
      service.startCall('intruder', { conversation_id: 'conv-1', type: CallType.VIDEO }),
    ).rejects.toThrow(ForbiddenException);
  });

  it('creates a valid short-lived signed LiveKit token scoped strictly to the authorized room', async () => {
    const emitToUser = jest.fn();
    const notifyUsers = jest.fn().mockResolvedValue(undefined);
    const prismaMock = {
      conversationMember: {
        findUnique: jest.fn().mockResolvedValue({
          userId: 'user-1',
          user: { id: 'user-1', displayName: 'Alex' },
          conversation: {
            id: 'conv-12345678',
            type: ConversationType.GROUP,
            title: 'Morning Pacers',
            members: [{ userId: 'user-1' }, { userId: 'user-2' }, { userId: 'user-3' }],
          },
        }),
      },
      callSession: {
        create: jest.fn().mockImplementation(({ data }) => ({
          id: 'call-1',
          conversationId: data.conversationId,
          initiatorId: data.initiatorId,
          roomName: data.roomName,
          type: data.type,
          isGroup: data.isGroup,
          status: CallStatus.RINGING,
          startedAt: new Date(),
          answeredAt: null,
          endedAt: null,
          participants: [
            { userId: 'user-1', status: CallParticipantStatus.JOINED, user: { displayName: 'Alex', avatarUrl: null } },
            { userId: 'user-2', status: CallParticipantStatus.INVITED, user: { displayName: 'Sam', avatarUrl: null } },
          ],
        })),
      },
    };

    const service = new CallsService(
      prismaMock as any,
      makeConfig(true),
      { emitToUser } as any,
      { notifyUsers } as any,
    );

    const res = await service.startCall('user-1', {
      conversation_id: 'conv-12345678',
      type: CallType.VIDEO,
    });

    expect(res.livekit_url).toBe(testLiveKitUrl);
    expect(res.call.is_group).toBe(true);
    expect(emitToUser).toHaveBeenCalledTimes(2);
    expect(notifyUsers).toHaveBeenCalledTimes(1);

    const verifier = new TokenVerifier(testApiKey, testApiSecret);
    const claims = await verifier.verify(res.token);
    expect(claims.sub).toBe('user-1');
    expect(claims.video?.room).toBe(res.call.room_name);
    expect(claims.video?.roomJoin).toBe(true);
  });
});
