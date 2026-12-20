import { Injectable } from '@nestjs/common';

export interface DailyTrainingPlanItem {
  day: number;
  title: string;
  target_duration_minutes: number;
  focus: string;
  tip: string;
}

@Injectable()
export class TrainingPlanService {
  getBeginnerDailyPlan(): DailyTrainingPlanItem[] {
    return [
      {
        day: 1,
        title: 'Brisk Foundation Walk',
        target_duration_minutes: 15,
        focus: 'Easy Aerobic',
        tip: 'Keep a steady cadence and upright posture throughout.',
      },
      {
        day: 2,
        title: 'Walk & Light Jog Intervals',
        target_duration_minutes: 20,
        focus: 'Pace Control',
        tip: 'Alternate 3 min brisk walk with 1 min easy jog.',
      },
      {
        day: 3,
        title: 'Active Recovery Stroll',
        target_duration_minutes: 15,
        focus: 'Recovery',
        tip: 'Stay relaxed and prioritize consistency over speed.',
      },
      {
        day: 4,
        title: '5K Tempo Builder',
        target_duration_minutes: 25,
        focus: 'Endurance',
        tip: 'Hold an even pace across the middle 15 minutes.',
      },
      {
        day: 5,
        title: 'Sprint Cadence Drills',
        target_duration_minutes: 20,
        focus: 'Speed',
        tip: 'Quick, light footfalls with natural arm swing.',
      },
      {
        day: 6,
        title: 'Steady Distance Walk/Run',
        target_duration_minutes: 30,
        focus: 'Stamina',
        tip: 'Hydrate beforehand and keep a conversational effort.',
      },
      {
        day: 7,
        title: 'Race Day Tune-Up',
        target_duration_minutes: 15,
        focus: 'Readiness',
        tip: 'Try a 15-minute Sprint challenge to log your benchmark.',
      },
    ];
  }
}
