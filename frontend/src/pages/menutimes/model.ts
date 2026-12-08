/** What GET /menu-times returns (the generated type marks every field optional, so the shape is spelled out here). */
export type MenuTime = { id: string; name: string; weekdays: number[]; startTime: string; endTime: string; categoryIds: string[]; categoryNames: string[]; active: boolean; activeNow: boolean }
