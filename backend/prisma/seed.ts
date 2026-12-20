import { PrismaClient, RaceType, RaceStatus, AntiCheatDecision, FriendshipStatus } from '@prisma/client';
import * as bcrypt from 'bcrypt';
import * as crypto from 'crypto';

const prisma = new PrismaClient();

function calculateLevel(totalDistanceMeters: number): number {
  const totalKm = Math.max(0, totalDistanceMeters / 1000);
  return Math.floor(totalKm / 10) + 1;
}

async function main() {
  if (process.env.NODE_ENV === 'production') {
    throw new Error('Refusing to run demo seed script in production environment.');
  }

  const rawPassword =
    process.env.SEED_DEFAULT_PASSWORD ||
    crypto.randomBytes(18).toString('base64url');
  const passwordHash = await bcrypt.hash(rawPassword, 12);

  if (!process.env.SEED_DEFAULT_PASSWORD) {
    console.log(
      'NOTE: Set SEED_DEFAULT_PASSWORD in .env before seeding to sign into seeded demo accounts.',
    );
  }

  const seedUsers = [
    {
      id: '11111111-1111-4111-8111-111111111101',
      email: 'daniel@walkingtogether.app',
      displayName: 'Daniel K.',
      friendCode: 'WT-DAN01',
      totalDistanceMeters: 128700,
      totalWins: 12,
      totalCalories: 9420,
      racesCompleted: 18,
    },
    {
      id: '11111111-1111-4111-8111-111111111102',
      email: 'sophie@walkingtogether.app',
      displayName: 'Sophie L.',
      friendCode: 'WT-SOP02',
      totalDistanceMeters: 102400,
      totalWins: 9,
      totalCalories: 7650,
      racesCompleted: 15,
    },
    {
      id: '11111111-1111-4111-8111-111111111103',
      email: 'james@walkingtogether.app',
      displayName: 'James T.',
      friendCode: 'WT-JAM03',
      totalDistanceMeters: 89600,
      totalWins: 7,
      totalCalories: 6810,
      racesCompleted: 13,
    },
    {
      id: '11111111-1111-4111-8111-111111111104',
      email: 'olivia@walkingtogether.app',
      displayName: 'Olivia M.',
      friendCode: 'WT-OLI04',
      totalDistanceMeters: 76300,
      totalWins: 6,
      totalCalories: 5790,
      racesCompleted: 11,
    },
    {
      id: '11111111-1111-4111-8111-111111111105',
      email: 'maya@walkingtogether.app',
      displayName: 'Maya V.',
      friendCode: 'WT-MAY05',
      totalDistanceMeters: 31500,
      totalWins: 2,
      totalCalories: 2430,
      racesCompleted: 6,
    },
    {
      id: '11111111-1111-4111-8111-111111111106',
      email: 'alex@walkingtogether.app',
      displayName: 'Alex Morgan',
      friendCode: 'WT-ALX06',
      totalDistanceMeters: 18400,
      totalWins: 3,
      totalCalories: 1390,
      racesCompleted: 5,
    },
  ];

  for (const u of seedUsers) {
    await prisma.user.upsert({
      where: { email: u.email },
      update: {},
      create: {
        id: u.id,
        email: u.email,
        passwordHash,
        displayName: u.displayName,
        friendCode: u.friendCode,
        isGuest: false,
        totalDistanceMeters: u.totalDistanceMeters,
        totalWins: u.totalWins,
        level: calculateLevel(u.totalDistanceMeters),
        totalCalories: u.totalCalories,
        racesCompleted: u.racesCompleted,
      },
    });
  }

  // Friendships
  const friendships = [
    {
      requesterId: '11111111-1111-4111-8111-111111111101',
      addresseeId: '11111111-1111-4111-8111-111111111102',
      status: FriendshipStatus.ACCEPTED,
    },
    {
      requesterId: '11111111-1111-4111-8111-111111111106',
      addresseeId: '11111111-1111-4111-8111-111111111101',
      status: FriendshipStatus.ACCEPTED,
    },
    {
      requesterId: '11111111-1111-4111-8111-111111111105',
      addresseeId: '11111111-1111-4111-8111-111111111106',
      status: FriendshipStatus.PENDING,
    },
  ];

  for (const f of friendships) {
    await prisma.friendship.upsert({
      where: {
        requesterId_addresseeId: {
          requesterId: f.requesterId,
          addresseeId: f.addresseeId,
        },
      },
      update: {},
      create: f,
    });
  }

  const now = new Date();
  const oneHourAgo = new Date(now.getTime() - 60 * 60 * 1000);
  const thirtyMinAgo = new Date(now.getTime() - 30 * 60 * 1000);
  const tenMinAgo = new Date(now.getTime() - 10 * 60 * 1000);
  const twentyMinFromNow = new Date(now.getTime() + 20 * 60 * 1000);
  const retentionDate = new Date(now.getTime() + 14 * 24 * 60 * 60 * 1000);

  // Sample finished sprint race
  await prisma.race.upsert({
    where: { id: '22222222-2222-4222-8222-222222222201' },
    update: {},
    create: {
      id: '22222222-2222-4222-8222-222222222201',
      creatorId: '11111111-1111-4111-8111-111111111101',
      opponentId: '11111111-1111-4111-8111-111111111102',
      type: RaceType.sprint,
      durationMinutes: 30,
      status: RaceStatus.finished,
      isPublic: true,
      startTime: oneHourAgo,
      endTime: thirtyMinAgo,
      creatorReady: true,
      opponentReady: true,
      creatorSubmitted: true,
      opponentSubmitted: true,
      creatorDistanceMeters: 5240,
      opponentDistanceMeters: 4890,
      creatorSteps: 6950,
      opponentSteps: 6520,
      creatorCalories: 368,
      opponentCalories: 342,
      winnerId: '11111111-1111-4111-8111-111111111101',
      creatorSuspicionScore: 0,
      opponentSuspicionScore: 0,
      creatorAntiCheatDecision: AntiCheatDecision.VALID,
      opponentAntiCheatDecision: AntiCheatDecision.VALID,
      creatorSuspicionEvents: [],
      opponentSuspicionEvents: [],
      statsApplied: true,
    },
  });

  // Sample live active race
  await prisma.race.upsert({
    where: { id: '22222222-2222-4222-8222-222222222202' },
    update: {},
    create: {
      id: '22222222-2222-4222-8222-222222222202',
      creatorId: '11111111-1111-4111-8111-111111111103',
      opponentId: '11111111-1111-4111-8111-111111111104',
      type: RaceType.sprint,
      durationMinutes: 30,
      status: RaceStatus.active,
      isPublic: true,
      startTime: tenMinAgo,
      endTime: twentyMinFromNow,
      creatorReady: true,
      opponentReady: true,
      creatorDistanceMeters: 1620,
      opponentDistanceMeters: 1510,
      creatorSteps: 2150,
      opponentSteps: 2010,
      creatorCalories: 112,
      opponentCalories: 105,
    },
  });

  // Sample waiting race with invite code
  await prisma.race.upsert({
    where: { id: '22222222-2222-4222-8222-222222222203' },
    update: {},
    create: {
      id: '22222222-2222-4222-8222-222222222203',
      creatorId: '11111111-1111-4111-8111-111111111106',
      type: RaceType.endurance,
      durationMinutes: 1440,
      status: RaceStatus.waiting,
      isPublic: true,
      inviteCode: 'WT-DEMO24',
      creatorReady: true,
    },
  });

  // Sample invalidated race demonstrating anti-cheat audit storage
  await prisma.race.upsert({
    where: { id: '22222222-2222-4222-8222-222222222204' },
    update: {},
    create: {
      id: '22222222-2222-4222-8222-222222222204',
      creatorId: '11111111-1111-4111-8111-111111111105',
      type: RaceType.sprint,
      durationMinutes: 15,
      status: RaceStatus.invalidated,
      isPublic: false,
      startTime: oneHourAgo,
      endTime: new Date(oneHourAgo.getTime() + 15 * 60 * 1000),
      creatorReady: true,
      creatorSubmitted: true,
      creatorDistanceMeters: 8400,
      creatorSteps: 400,
      creatorCalories: 210,
      creatorSuspicionScore: 130,
      creatorAntiCheatDecision: AntiCheatDecision.INVALIDATED,
      creatorSuspicionEvents: [
        {
          code: 'MOCK_LOCATION',
          points: 100,
          timestamp: oneHourAgo.toISOString(),
          message: 'Mock GPS provider detected during active race.',
        },
        {
          code: 'STEP_DISTANCE_MISMATCH',
          points: 30,
          timestamp: oneHourAgo.toISOString(),
          message: 'Expected ~296m from 400 steps vs 8400m reported (96.5% mismatch).',
        },
      ],
      statsApplied: true,
    },
  });

  // Sample raw telemetry point for finished race
  await prisma.raceProgressPoint.createMany({
    skipDuplicates: true,
    data: [
      {
        id: '33333333-3333-4333-8333-333333333301',
        raceId: '22222222-2222-4222-8222-222222222201',
        userId: '11111111-1111-4111-8111-111111111101',
        recordedAt: oneHourAgo,
        latitude: 35.6892,
        longitude: 51.389,
        accuracy: 8.5,
        distanceMeters: 0,
        steps: 0,
        calories: 0,
        speedKmh: 0,
        accelerationMagnitude: 9.81,
        mockLocation: false,
        provider: 'gps',
        expiresAt: retentionDate,
      },
      {
        id: '33333333-3333-4333-8333-333333333302',
        raceId: '22222222-2222-4222-8222-222222222201',
        userId: '11111111-1111-4111-8111-111111111101',
        recordedAt: new Date(oneHourAgo.getTime() + 12_000),
        latitude: 35.68948,
        longitude: 51.38915,
        accuracy: 9.2,
        distanceMeters: 34.1,
        steps: 45,
        calories: 2.5,
        speedKmh: 10.2,
        accelerationMagnitude: 11.4,
        mockLocation: false,
        provider: 'gps',
        expiresAt: retentionDate,
      },
    ],
  });

  console.log('Seed completed successfully: 6 users, 3 friendships, 4 races.');
}

main()
  .catch((err) => {
    console.error('Seed failed:', err);
    process.exit(1);
  })
  .finally(async () => {
    await prisma.$disconnect();
  });
