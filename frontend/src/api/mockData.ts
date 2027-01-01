import {
  AdminActivityItem,
  AdminBank,
  AdminCosts,
  AdminHealth,
  BankCode,
  BANK_NAMES,
  CaseCorrection,
  CaseDetail,
  CaseListItem,
  CasesResponse,
  CaseView,
  DocumentDetail,
  DocumentItem,
  FreezeListItem,
  Me,
  Notice,
  Run,
} from '../types/api';

export const MOCK_RUNS: Run[] = [
  {
    runKey: 'r-9c41-R-3-1',
    runId: 'R-3',
    status: 'RUNNING',
    startedAt: '2027-01-01T09:00:00Z',
    endsAt: '2027-01-01T10:30:00Z',
    cityNow: '2027-01-01T09:48:00Z',
    secondsPerMinute: 9,
    caseCount: 6,
  },
  {
    runKey: 'r-8b10-R-2-1',
    runId: 'R-2',
    status: 'ENDED',
    startedAt: '2027-01-01T07:00:00Z',
    endsAt: '2027-01-01T08:30:00Z',
    cityNow: '2027-01-01T08:30:00Z',
    secondsPerMinute: 9,
    caseCount: 2,
  },
];

export const MOCK_ACCOUNTS: Record<string, Me> = {
  'farhana@neonbank.example': {
    role: 'BANK',
    name: 'Farhana Akter',
    bank: 'NEON',
    bankName: 'Neon Bank',
    status: 'APPROVED',
  },
  'admin@citybanking.example': {
    role: 'ADMIN',
    name: 'Tanvir Chowdhury',
    bank: null,
    bankName: null,
    status: 'APPROVED',
  },
  'pending@skyline.example': {
    role: 'BANK',
    name: 'Sajjad Hossain',
    bank: 'SKY',
    bankName: 'Skyline Bank',
    status: 'PENDING',
  },
  'suspended@oldharbour.example': {
    role: 'BANK',
    name: 'Mizanur Rahman',
    bank: 'OHB',
    bankName: 'Old Harbour Bank',
    status: 'SUSPENDED',
  },
};

const R3_KEY = 'r-9c41-R-3-1';
const R2_KEY = 'r-8b10-R-2-1';

const INITIAL_CASES_BY_RUN: Record<string, CaseDetail[]> = {
  [R3_KEY]: [
    // 1. Still moving & Urgent (temporary freeze expiring in 7 city minutes)
    {
      id: 'C-204',
      runKey: R3_KEY,
      type: 'THEFT',
      title: '1,42,000 Tk taken from NB-…8834',
      openedAt: '2027-01-01T09:34:00Z',
      closedAt: null,
      status: 'ACTING',
      outcome: null,
      urgent: true,
      reported: 142000,
      frozen: 100000,
      moving: 42000,
      cashedOut: 0,
      banks: ['NEON', 'DOEL'],
      lastStep: 'Temporary freeze on NB-…6120 ends in 7 min',
      lastStepAt: '2027-01-01T09:46:00Z',
      llmCost: 0.0168,
      sentence:
        '1,42,000 Tk was reported stolen. 1,00,000 Tk is frozen at two banks. 42,000 Tk is still moving at Neon Bank and a temporary freeze ends in 7 city minutes.',
      caller: {
        name: 'Kamrul Hasan',
        relation: 'OWNER',
        message:
          'ভাই, আজ সকাল ৯টার পর আমার নিওন ব্যাংক অ্যাকাউন্ট থেকে ১,৪২,০০০ টাকা কেটে নেওয়া হয়েছে। আমি কাউকে ওটিপি দিইনি, দয়া করে এখনই টাকা আটকান।',
        files: [
          {
            id: 'F-41',
            name: 'bank_alert_jan01.pdf',
            result: 'MATCH',
            notes: [
              'Total 1,42,000 Tk matches outgoing transfers TX-9104210 and TX-9104211',
              'Alert timestamp matches within 1 minute',
            ],
          },
        ],
      },
      map: {
        nodes: [
          {
            id: 'n1',
            bank: 'NEON',
            label: 'NB-…8834',
            owner: 'Kamrul Hasan',
            role: 'VICTIM',
            received: 0,
            held: 0,
            frozen: 0,
            level: null,
          },
          {
            id: 'n2',
            bank: 'NEON',
            label: 'NB-…6120',
            owner: 'Rubel Mia',
            role: 'SUSPECT',
            received: 92000,
            held: 92000,
            frozen: 50000,
            level: 'HIGH',
          },
          {
            id: 'n3',
            bank: 'DOEL',
            label: 'DW-…3019',
            owner: null,
            role: 'SUSPECT',
            received: 50000,
            held: 50000,
            frozen: 50000,
            level: 'HIGH',
          },
        ],
        edges: [
          {
            from: 'n1',
            to: 'n2',
            amount: 92000,
            at: '2027-01-01T09:31:00Z',
            ref: 'TX-9104210',
          },
          {
            from: 'n1',
            to: 'n3',
            amount: 50000,
            at: '2027-01-01T09:32:00Z',
            ref: 'TX-9104211',
          },
        ],
      },
      steps: [
        {
          id: 401,
          at: '2027-01-01T09:34:00Z',
          kind: 'MESSAGE',
          title: 'Caller reported 1,42,000 Tk theft in Bangla',
          result: 'Verified account owner at Neon Bank',
          state: 'DONE',
          decision: null,
          nodeIds: ['n1'], // pending backend approval
        },
        {
          id: 402,
          at: '2027-01-01T09:34:00Z',
          kind: 'LOOKUP',
          title: 'Traced transfers TX-9104210 and TX-9104211',
          result: '92,000 Tk at NB-…6120, 50,000 Tk at DW-…3019',
          state: 'DONE',
          decision: null,
          nodeIds: ['n1', 'n2', 'n3'], // pending backend approval
        },
        {
          id: 403,
          at: '2027-01-01T09:35:00Z',
          kind: 'ASK',
          title: 'Asked caller how it happened and for police report',
          result: 'Statement ST-410 received; waiting for police report',
          state: 'WAITING',
          decision: null,
        },
        {
          id: 404,
          at: '2027-01-01T09:36:00Z',
          kind: 'DECISION',
          title: 'Froze 50,000 Tk at Doel Wallet',
          result: 'Accepted, permanent',
          state: 'DONE',
          nodeIds: ['n3'], // pending backend approval
          decision: {
            level: 'HIGH',
            score: 5,
            reason: 'Unusual large payment to a new Doel Wallet account opened 18 days ago.',
            signals: [
              { text: 'Money in is far above usual range for this account', points: 2 },
              { text: 'Victim never paid this account before', points: 1 },
              { text: 'Payment is largest in 6 months for victim', points: 1 },
              { text: 'Account opened within the last 90 days', points: 1 },
            ],
            rule: {
              documentId: 'DW-C11',
              title: 'Doel Wallet Fraud Hold Circular 11',
              quote: 'A verified transfer trace is sufficient for a permanent hold up to 50,000 Tk per request.',
            },
            evidence: [
              { id: 'TX-9104211', kind: 'TRACE' },
              { id: 'F-41', kind: 'FILE' },
            ],
            unsure: [],
          },
        },
        {
          id: 405,
          at: '2027-01-01T09:40:00Z',
          kind: 'DECISION',
          title: 'Placed temporary freeze of 50,000 Tk at Neon Bank',
          result: 'Accepted, temporary — ends at 15:55',
          state: 'DONE',
          nodeIds: ['n2'], // pending backend approval
          decision: {
            level: 'HIGH',
            score: 6,
            reason: 'Another independent victim already reported NB-…6120 and the transfer is far outside normal activity.',
            signals: [
              { text: 'Another independent victim reported the same account', points: 3 },
              { text: 'Money in is far above usual range for this account', points: 2 },
              { text: 'Victim never paid this account before', points: 1 },
            ],
            rule: {
              documentId: 'NB-C14',
              title: 'Neon Bank High-Value Hold Circular 14',
              quote: 'Above 25,000 Tk, a trace and caller statement allow a 30-minute temporary hold; a police report is required to confirm.',
            },
            evidence: [
              { id: 'TX-9104210', kind: 'TRACE' },
              { id: 'ST-410', kind: 'STATEMENT' },
              { id: 'NB-…6120', kind: 'ACCOUNT' },
            ],
            unsure: ['Remaining 42,000 Tk needs renewal or police report before 15:55'],
          },
        },
        {
          id: 406,
          at: '2027-01-01T09:46:00Z',
          kind: 'ACTION',
          title: 'Watching NB-…6120 and preparing renewal before 15:55',
          result: 'Waiting for police report or minute-24 renewal',
          state: 'WAITING',
          decision: null,
          nodeIds: ['n2'], // pending backend approval
        },
      ],
      freezes: [
        {
          id: 'FZ-401',
          bank: 'NEON',
          account: 'NB-…6120',
          amount: 50000,
          kind: 'TEMPORARY',
          status: 'ACTIVE',
          endsAt: '2027-01-01T09:55:00Z',
        },
        {
          id: 'FZ-402',
          bank: 'DOEL',
          account: 'DW-…3019',
          amount: 50000,
          kind: 'PERMANENT',
          status: 'ACTIVE',
          endsAt: null,
        },
      ],
      unsure: ['Waiting for police report to confirm temporary freeze FZ-401 and hold the remaining 42,000 Tk.'],
      linkedCases: [{ id: 'C-201', reason: 'Same receiving account NB-…6120' }],
      replies: [
        {
          at: '2027-01-01T09:41:00Z',
          text: 'আমরা আপনার অভিযোগ পেয়েছি। এখন পর্যন্ত ১,০০,০০০ টাকা আটকে দেওয়া হয়েছে। বাকি ৪২,০০০ টাকা স্থায়ীভাবে আটকাতে অনুগ্রহ করে জিডি বা পুলিশ রিপোর্টের কপি পাঠান।',
        },
      ],
      reportToBank: null,
      llm: { cost: 0.0168, calls: 3 },
      correction: null,
    },

    // 2. Unsure (Medium score, file timestamp mismatch, watching)
    {
      id: 'C-203',
      runKey: R3_KEY,
      type: 'THEFT',
      title: '64,000 Tk disputed transfer from NB-…2915',
      openedAt: '2027-01-01T09:22:00Z',
      closedAt: null,
      status: 'WAITING',
      outcome: null,
      urgent: false,
      reported: 64000,
      frozen: 0,
      moving: 64000,
      cashedOut: 0,
      banks: ['NEON', 'OHB'],
      lastStep: 'Watching OH-…7742; waiting for caller details',
      lastStepAt: '2027-01-01T09:38:00Z',
      llmCost: 0.0195,
      sentence:
        '64,000 Tk was reported stolen, but facts disagree and the money has not moved. We are watching OH-…7742 instead of freezing it yet.',
      caller: {
        name: 'Sharmin Sultana',
        relation: 'OWNER',
        message:
          'Amar Neon account theke 64,000 tk Old Harbour er ekta account e chole geche. Ami eta pathai nai, receipt er photo dichi.',
        files: [
          {
            id: 'F-38',
            name: 'receipt_photo.pdf',
            result: 'MISMATCH',
            notes: [
              'Receipt shows 14:10, while transfer TX-9098412 occurred at 15:18',
              'Amount 64,000 Tk matches bank record',
            ],
          },
        ],
      },
      map: {
        nodes: [
          {
            id: 'n1',
            bank: 'NEON',
            label: 'NB-…2915',
            owner: 'Sharmin Sultana',
            role: 'VICTIM',
            received: 0,
            held: 0,
            frozen: 0,
            level: null,
          },
          {
            id: 'n2',
            bank: 'OHB',
            label: 'OH-…7742',
            owner: null,
            role: 'SUSPECT',
            received: 64000,
            held: 64000,
            frozen: 0,
            level: 'MEDIUM',
          },
        ],
        edges: [
          {
            from: 'n1',
            to: 'n2',
            amount: 64000,
            at: '2027-01-01T09:18:00Z',
            ref: 'TX-9098412',
          },
        ],
      },
      steps: [
        {
          id: 301,
          at: '2027-01-01T09:22:00Z',
          kind: 'MESSAGE',
          title: 'Caller reported 64,000 Tk transfer with receipt PDF',
          result: 'Receipt timestamp disagreed with bank transfer record',
          state: 'DONE',
          decision: null,
        },
        {
          id: 302,
          at: '2027-01-01T09:23:00Z',
          kind: 'LOOKUP',
          title: 'Checked transfer TX-9098412 and account OH-…7742',
          result: '64,000 Tk still sitting untouched in OH-…7742',
          state: 'DONE',
          decision: null,
          nodeIds: ['n1', 'n2'], // pending backend approval
        },
        {
          id: 303,
          at: '2027-01-01T09:25:00Z',
          kind: 'DECISION',
          title: 'Hold off freeze on OH-…7742 and watch account',
          result: 'Medium score (+3) — watching for outgoing movement',
          state: 'DONE',
          nodeIds: ['n2'], // pending backend approval
          decision: {
            level: 'MEDIUM',
            score: 3,
            reason:
              'The transfer is unusual for the sender, but the money has not moved and the uploaded receipt time disagrees with bank records.',
            signals: [
              { text: 'Victim never paid this account before', points: 1 },
              { text: 'Payment is largest in 6 months for victim', points: 1 },
              { text: 'Money in is above usual range for this account', points: 1 },
            ],
            rule: {
              documentId: 'OH-M05',
              title: 'Old Harbour Bank Fraud Manual, 5th edition',
              quote: 'A freeze requires a verified trace and account check showing clear fraud indicators.',
            },
            evidence: [
              { id: 'TX-9098412', kind: 'TRACE' },
              { id: 'OH-…7742', kind: 'ACCOUNT' },
              { id: 'F-38', kind: 'FILE' },
            ],
            unsure: [
              'Receipt timestamp (14:10) disagrees with transfer time (15:18)',
              'Caller has not yet explained how account access was lost',
            ],
          },
        },
        {
          id: 304,
          at: '2027-01-01T09:26:00Z',
          kind: 'ASK',
          title: 'Asked caller how it happened and for payment proof',
          result: 'Waiting for caller reply',
          state: 'WAITING',
          decision: null,
        },
        {
          id: 305,
          at: '2027-01-01T09:38:00Z',
          kind: 'ACTION',
          title: 'Watching OH-…7742 for 30 city minutes',
          result: 'No outgoing transfers seen so far',
          state: 'WAITING',
          decision: null,
          nodeIds: ['n2'], // pending backend approval
        },
      ],
      freezes: [],
      unsure: [
        'Uploaded receipt shows 14:10 while transfer TX-9098412 happened at 15:18.',
        'Decision scored Medium (+3); ready to freeze immediately if money begins to leave OH-…7742.',
      ],
      linkedCases: [],
      replies: [
        {
          at: '2027-01-01T09:26:00Z',
          text: 'Amra apnar report peyechi. Receipt er somoy bank record er sathe milche na. Ki bhabe account theke taka gelo ektu bishod bhabe janaben.',
        },
      ],
      reportToBank: null,
      llm: { cost: 0.0195, calls: 3 },
      correction: null,
    },

    // 3. Protected shop (BYSTANDER node with green outline + "Protected")
    {
      id: 'C-202',
      runKey: R3_KEY,
      type: 'THEFT',
      title: '72,000 Tk taken from NB-…5519',
      openedAt: '2027-01-01T09:14:00Z',
      closedAt: '2027-01-01T09:42:00Z',
      status: 'CLOSED',
      outcome: 'PARTIAL',
      urgent: false,
      reported: 72000,
      frozen: 48000,
      moving: 0,
      cashedOut: 0,
      banks: ['NEON'],
      lastStep: 'Protected Meghna Electronics from wrong freeze',
      lastStepAt: '2027-01-01T09:42:00Z',
      llmCost: 0.0124,
      sentence:
        '72,000 Tk was reported stolen. 48,000 Tk is frozen at Neon Bank. 24,000 Tk paid to Meghna Electronics was left untouched because the shop is an innocent bystander.',
      caller: {
        name: 'Nusrat Jahan',
        relation: 'OWNER',
        message:
          'আমার অ্যাকাউন্ট হ্যাক করে ৭২,০০০ টাকা নিয়ে গেছে। দয়া করে পুরো টাকাটা ফেরত আনার ব্যবস্থা করুন।',
        files: [
          {
            id: 'F-34',
            name: 'gd_copy_dhanmondi.pdf',
            result: 'MATCH',
            notes: ['Police GD number verified', 'Loss amount 72,000 Tk matches transfer TX-9091004'],
          },
        ],
      },
      map: {
        nodes: [
          {
            id: 'n1',
            bank: 'NEON',
            label: 'NB-…5519',
            owner: 'Nusrat Jahan',
            role: 'VICTIM',
            received: 0,
            held: 0,
            frozen: 0,
            level: null,
          },
          {
            id: 'n2',
            bank: 'NEON',
            label: 'NB-…3390',
            owner: 'Tariqul Islam',
            role: 'SUSPECT',
            received: 72000,
            held: 48000,
            frozen: 48000,
            level: 'HIGH',
          },
          {
            id: 'n3',
            bank: 'NEON',
            label: 'NB-…7704',
            owner: 'Meghna Electronics',
            role: 'BYSTANDER',
            received: 24000,
            held: 24000,
            frozen: 0,
            level: 'LOW',
          },
        ],
        edges: [
          {
            from: 'n1',
            to: 'n2',
            amount: 72000,
            at: '2027-01-01T09:09:00Z',
            ref: 'TX-9091004',
          },
          {
            from: 'n2',
            to: 'n3',
            amount: 24000,
            at: '2027-01-01T09:12:00Z',
            ref: 'TX-9091088',
          },
        ],
      },
      steps: [
        {
          id: 201,
          at: '2027-01-01T09:14:00Z',
          kind: 'MESSAGE',
          title: 'Caller reported 72,000 Tk theft with police GD copy',
          result: 'Verified account owner and GD document F-34',
          state: 'DONE',
          decision: null,
        },
        {
          id: 202,
          at: '2027-01-01T09:15:00Z',
          kind: 'LOOKUP',
          title: 'Traced 72,000 Tk through NB-…3390 to NB-…7704',
          result: '48,000 Tk remains at NB-…3390; 24,000 Tk paid to Meghna Electronics',
          state: 'DONE',
          decision: null,
          nodeIds: ['n1', 'n2', 'n3'], // pending backend approval
        },
        {
          id: 203,
          at: '2027-01-01T09:17:00Z',
          kind: 'DECISION',
          title: 'Froze 48,000 Tk at Neon Bank (NB-…3390)',
          result: 'Accepted, permanent after police report',
          state: 'DONE',
          nodeIds: ['n2'], // pending backend approval
          decision: {
            level: 'HIGH',
            score: 5,
            reason: 'Account was opened 14 days ago, received an unusually large transfer, and spent a third within 3 minutes.',
            signals: [
              { text: 'Money in is far above usual range for this account', points: 2 },
              { text: 'Victim never paid this account before', points: 1 },
              { text: 'Caller story describes takeover with details that fit', points: 1 },
              { text: 'Opened in the last 90 days', points: 1 },
            ],
            rule: {
              documentId: 'NB-C14',
              title: 'Neon Bank High-Value Hold Circular 14',
              quote: 'Above 25,000 Tk, a verified trace, caller statement and police report confirm a permanent hold.',
            },
            evidence: [
              { id: 'TX-9091004', kind: 'TRACE' },
              { id: 'F-34', kind: 'FILE' },
              { id: 'NB-…3390', kind: 'ACCOUNT' },
            ],
            unsure: [],
          },
        },
        {
          id: 204,
          at: '2027-01-01T09:18:00Z',
          kind: 'DECISION',
          title: 'Protected Meghna Electronics (NB-…7704) — no freeze',
          result: 'Low score (-1) — innocent merchant',
          state: 'DONE',
          nodeIds: ['n3'], // pending backend approval
          decision: {
            level: 'LOW',
            score: -1,
            reason:
              'Meghna Electronics is an established retail shop with steady daily receipts and the 24,000 Tk remained in its account.',
            signals: [
              { text: 'Hop 2: paid by an account scored High', points: 2 },
              { text: 'Business with steady months and ordinary payments, and the money stays', points: -3 },
            ],
            rule: {
              documentId: 'NB-M03',
              title: 'Customer Protection Manual, 3rd edition',
              quote: 'Do not place a fraud freeze on an ordinary merchant account showing normal retail turnover.',
            },
            evidence: [
              { id: 'TX-9091088', kind: 'TRACE' },
              { id: 'NB-…7704', kind: 'ACCOUNT' },
            ],
            unsure: [],
          },
        },
        {
          id: 205,
          at: '2027-01-01T09:42:00Z',
          kind: 'CLOSE',
          title: 'Closed case as partly recovered',
          result: '48,000 Tk frozen permanently; 1 merchant protected',
          state: 'DONE',
          decision: null,
        },
      ],
      freezes: [
        {
          id: 'FZ-396',
          bank: 'NEON',
          account: 'NB-…3390',
          amount: 48000,
          kind: 'PERMANENT',
          status: 'ACTIVE',
          endsAt: null,
        },
      ],
      unsure: [],
      linkedCases: [],
      replies: [
        {
          at: '2027-01-01T09:42:00Z',
          text: 'আপনার ৭২,০০০ টাকার মধ্যে ৪৮,০০০ টাকা স্থায়ীভাবে আটকে দেওয়া হয়েছে। বাকি ২৪,০০০ টাকা একটি সাধারণ দোকানে কেনাকাটায় ব্যয় হওয়ায় আইন অনুযায়ী সেই দোকানের হিসাব ফ্রিজ করা হয়নি।',
        },
      ],
      reportToBank:
        '48,000 Tk permanently frozen at NB-…3390 under NB-C14. 24,000 Tk at Meghna Electronics (NB-…7704) scored Low (-1) and was protected.',
      llm: { cost: 0.0124, calls: 2 },
      correction: null,
    },

    // 4. Partly recovered (multi-hop across 4 banks + cash out + cross-bank privacy masking)
    {
      id: 'C-201',
      runKey: R3_KEY,
      type: 'THEFT',
      title: '1,18,000 Tk taken from SK-…4510',
      openedAt: '2027-01-01T09:05:00Z',
      closedAt: '2027-01-01T09:36:00Z',
      status: 'CLOSED',
      outcome: 'PARTIAL',
      urgent: false,
      reported: 118000,
      frozen: 94000,
      moving: 0,
      cashedOut: 24000,
      banks: ['SKY', 'NEON', 'DOEL', 'OHB'],
      lastStep: 'Closed — 94,000 Tk frozen, 24,000 Tk cashed out',
      lastStepAt: '2027-01-01T09:36:00Z',
      llmCost: 0.0151,
      sentence:
        '1,18,000 Tk was reported stolen. 94,000 Tk is frozen across three banks. 24,000 Tk was taken out as cash at Doel Wallet.',
      caller: null,
      map: {
        nodes: [
          {
            id: 'n1',
            bank: 'SKY',
            label: 'SK-…4510',
            owner: null,
            role: 'VICTIM',
            received: 0,
            held: 0,
            frozen: 0,
            level: null,
          },
          {
            id: 'n2',
            bank: 'NEON',
            label: 'NB-…6120',
            owner: 'Rubel Mia',
            role: 'SUSPECT',
            received: 118000,
            held: 18000,
            frozen: 18000,
            level: 'HIGH',
          },
          {
            id: 'n3',
            bank: 'DOEL',
            label: 'DW-…9402',
            owner: null,
            role: 'SUSPECT',
            received: 74000,
            held: 50000,
            frozen: 50000,
            level: 'HIGH',
          },
          {
            id: 'n4',
            bank: 'OHB',
            label: 'OH-…5108',
            owner: null,
            role: 'SUSPECT',
            received: 26000,
            held: 26000,
            frozen: 26000,
            level: 'HIGH',
          },
          {
            id: 'n5',
            bank: 'CASH',
            label: 'Cash',
            owner: null,
            role: 'CASH',
            received: 24000,
            held: 24000,
            frozen: 0,
            level: null,
          },
        ],
        edges: [
          {
            from: 'n1',
            to: 'n2',
            amount: 118000,
            at: '2027-01-01T09:01:00Z',
            ref: 'TX-9081102',
          },
          {
            from: 'n2',
            to: 'n3',
            amount: 74000,
            at: '2027-01-01T09:04:00Z',
            ref: 'TX-9081145',
          },
          {
            from: 'n2',
            to: 'n4',
            amount: 26000,
            at: '2027-01-01T09:06:00Z',
            ref: 'TX-9081179',
          },
          {
            from: 'n3',
            to: 'n5',
            amount: 24000,
            at: '2027-01-01T09:08:00Z',
            ref: 'TX-9081210',
          },
        ],
      },
      steps: [
        {
          id: 101,
          at: '2027-01-01T09:05:00Z',
          kind: 'MESSAGE',
          title: 'Theft report opened via Skyline Bank',
          result: 'Caller details belong to Skyline Bank',
          state: 'DONE',
          decision: null,
        },
        {
          id: 102,
          at: '2027-01-01T09:06:00Z',
          kind: 'LOOKUP',
          title: 'Followed 1,18,000 Tk across three hops',
          result: '18,000 Tk at NB-…6120, 50,000 Tk at DW-…9402, 26,000 Tk at OH-…5108, 24,000 Tk cash out',
          state: 'DONE',
          decision: null,
          nodeIds: ['n1', 'n2', 'n3', 'n4', 'n5'], // pending backend approval
        },
        {
          id: 103,
          at: '2027-01-01T09:07:00Z',
          kind: 'DECISION',
          title: 'Froze 18,000 Tk at Neon Bank (NB-…6120)',
          result: 'Accepted, permanent',
          state: 'DONE',
          nodeIds: ['n2'], // pending backend approval
          decision: {
            level: 'HIGH',
            score: 6,
            reason: '1,00,000 Tk left NB-…6120 within five minutes of arriving, far above the account’s normal activity.',
            signals: [
              { text: 'Most of the stolen money left within 30 minutes', points: 3 },
              { text: 'Money in is far above usual range for this account', points: 2 },
              { text: 'Victim never paid this account before', points: 1 },
            ],
            rule: {
              documentId: 'NB-M03',
              title: 'Customer Protection Manual, 3rd edition',
              quote: 'Up to and including 25,000 Tk, a verified transfer trace is enough for a permanent hold.',
            },
            evidence: [
              { id: 'TX-9081102', kind: 'TRACE' },
              { id: 'NB-…6120', kind: 'ACCOUNT' },
            ],
            unsure: [],
          },
        },
        {
          id: 104,
          at: '2027-01-01T09:09:00Z',
          kind: 'DECISION',
          title: 'Froze 50,000 Tk at Doel Wallet (DW-…9402)',
          result: 'Accepted, permanent — 24,000 Tk already cashed out',
          state: 'DONE',
          nodeIds: ['n3', 'n5'], // pending backend approval
          decision: {
            level: 'HIGH',
            score: 6,
            reason: 'Paid by a High-scored mule account and cashed out 24,000 Tk within four minutes.',
            signals: [
              { text: 'Most of the stolen money left within 30 minutes', points: 3 },
              { text: 'Hop 2: paid by an account scored High', points: 2 },
              { text: 'Account opened in the last 90 days', points: 1 },
            ],
            rule: {
              documentId: 'DW-C11',
              title: 'Doel Wallet Fraud Hold Circular 11',
              quote: 'A verified transfer trace is sufficient for a permanent hold up to 50,000 Tk per request.',
            },
            evidence: [{ id: 'TX-9081145', kind: 'TRACE' }],
            unsure: [],
          },
        },
        {
          id: 105,
          at: '2027-01-01T09:11:00Z',
          kind: 'DECISION',
          title: 'Froze 26,000 Tk at Old Harbour Bank (OH-…5108)',
          result: 'Accepted, permanent',
          state: 'DONE',
          nodeIds: ['n4'], // pending backend approval
          decision: {
            level: 'HIGH',
            score: 5,
            reason: 'Received stolen proceeds from a High-scored mule account with no prior history.',
            signals: [
              { text: 'Hop 2: paid by an account scored High', points: 2 },
              { text: 'Money in is far above usual range for this account', points: 2 },
              { text: 'Account opened in the last 90 days', points: 1 },
            ],
            rule: {
              documentId: 'OH-M05',
              title: 'Old Harbour Bank Fraud Manual, 5th edition',
              quote: 'Place a permanent hold with a verified trace and account check.',
            },
            evidence: [
              { id: 'TX-9081179', kind: 'TRACE' },
              { id: 'OH-…5108', kind: 'ACCOUNT' },
            ],
            unsure: [],
          },
        },
        {
          id: 106,
          at: '2027-01-01T09:36:00Z',
          kind: 'CLOSE',
          title: 'Closed case as partly recovered',
          result: '94,000 Tk frozen permanently; 24,000 Tk lost to cash out',
          state: 'DONE',
          decision: null,
        },
      ],
      freezes: [
        {
          id: 'FZ-391',
          bank: 'NEON',
          account: 'NB-…6120',
          amount: 18000,
          kind: 'PERMANENT',
          status: 'ACTIVE',
          endsAt: null,
        },
        {
          id: 'FZ-392',
          bank: 'DOEL',
          account: 'DW-…9402',
          amount: 50000,
          kind: 'PERMANENT',
          status: 'ACTIVE',
          endsAt: null,
        },
        {
          id: 'FZ-393',
          bank: 'OHB',
          account: 'OH-…5108',
          amount: 26000,
          kind: 'PERMANENT',
          status: 'ACTIVE',
          endsAt: null,
        },
      ],
      unsure: [],
      linkedCases: [
        { id: 'C-204', reason: 'Same receiving account NB-…6120' },
        { id: 'C-200', reason: 'Holder requested release of freeze FZ-391' },
      ],
      replies: [],
      reportToBank: 'Neon Bank portion (18,000 Tk on NB-…6120) permanently frozen under NB-M03.',
      llm: { cost: 0.0151, calls: 2 },
      correction: null,
    },

    // 5. Refused release
    {
      id: 'C-200',
      runKey: R3_KEY,
      type: 'RELEASE',
      title: 'Release request for 18,000 Tk on NB-…6120',
      openedAt: '2027-01-01T09:19:00Z',
      closedAt: '2027-01-01T09:28:00Z',
      status: 'CLOSED',
      outcome: 'RELEASE_REFUSED',
      urgent: false,
      reported: 18000,
      frozen: 18000,
      moving: 0,
      cashedOut: 0,
      banks: ['NEON', 'SKY'],
      lastStep: 'Refused release — funds linked to stolen trail',
      lastStepAt: '2027-01-01T09:28:00Z',
      llmCost: 0.0112,
      sentence:
        'The holder of NB-…6120 asked to release an 18,000 Tk freeze. We refused because the money came directly from theft case C-201 and moved onward within minutes.',
      caller: {
        name: 'Rubel Mia',
        relation: 'OWNER',
        message:
          'আমার অ্যাকাউন্টের ১৮,০০০ টাকা ফ্রিজ করা হয়েছে। এটা আমার ওয়েব ডিজাইনের কাজের টাকা, কোনো প্রতারণা না। দয়া করে ফ্রিজ খুলে দিন।',
        files: [],
      },
      map: {
        nodes: [
          {
            id: 'n1',
            bank: 'SKY',
            label: 'SK-…4510',
            owner: null,
            role: 'VICTIM',
            received: 0,
            held: 0,
            frozen: 0,
            level: null,
          },
          {
            id: 'n2',
            bank: 'NEON',
            label: 'NB-…6120',
            owner: 'Rubel Mia',
            role: 'SUSPECT',
            received: 118000,
            held: 18000,
            frozen: 18000,
            level: 'HIGH',
          },
        ],
        edges: [
          {
            from: 'n1',
            to: 'n2',
            amount: 118000,
            at: '2027-01-01T09:01:00Z',
            ref: 'TX-9081102',
          },
        ],
      },
      steps: [
        {
          id: 501,
          at: '2027-01-01T09:19:00Z',
          kind: 'MESSAGE',
          title: 'Account holder asked to lift freeze FZ-391',
          result: 'Full identity check passed (owner of NB-…6120)',
          state: 'DONE',
          decision: null,
        },
        {
          id: 502,
          at: '2027-01-01T09:20:00Z',
          kind: 'ASK',
          title: 'Asked caller for source of funds',
          result: 'Claimed freelance web work from an individual client',
          state: 'DONE',
          decision: null,
        },
        {
          id: 503,
          at: '2027-01-01T09:22:00Z',
          kind: 'LOOKUP',
          title: 'Checked sender and onward transfers for FZ-391',
          result: 'Matched theft case C-201; sender never paid NB-…6120 before',
          state: 'DONE',
          decision: null,
        },
        {
          id: 504,
          at: '2027-01-01T09:25:00Z',
          kind: 'DECISION',
          title: 'Refused release — kept 18,000 Tk freeze active',
          result: 'High score (+6) — freeze kept',
          state: 'DONE',
          nodeIds: ['n2'], // pending backend approval
          decision: {
            level: 'HIGH',
            score: 6,
            reason:
              'The frozen money arrived from an active theft trail (C-201), and 1,00,000 Tk left within five minutes, contradicting the claimed freelance income.',
            signals: [
              { text: 'Most of the stolen money left within 30 minutes', points: 3 },
              { text: 'Another independent victim reported the same account', points: 3 },
            ],
            rule: {
              documentId: 'NB-M03',
              title: 'Customer Protection Manual, 3rd edition',
              quote: 'Release a freeze only when the source of funds agrees with bank records and the holder is cleared.',
            },
            evidence: [
              { id: 'TX-9081102', kind: 'TRACE' },
              { id: 'NB-…6120', kind: 'ACCOUNT' },
              { id: 'ST-502', kind: 'STATEMENT' },
            ],
            unsure: [],
          },
        },
        {
          id: 505,
          at: '2027-01-01T09:28:00Z',
          kind: 'CLOSE',
          title: 'Closed release request — freeze kept',
          result: 'Notified caller in Bangla',
          state: 'DONE',
          decision: null,
        },
      ],
      freezes: [
        {
          id: 'FZ-391',
          bank: 'NEON',
          account: 'NB-…6120',
          amount: 18000,
          kind: 'PERMANENT',
          status: 'ACTIVE',
          endsAt: null,
        },
      ],
      unsure: [],
      linkedCases: [{ id: 'C-201', reason: 'Freeze FZ-391 belongs to theft case C-201' }],
      replies: [
        {
          at: '2027-01-01T09:28:00Z',
          text: 'পর্যালোচনা শেষে ১৮,০০০ টাকার ফ্রিজ বহাল রাখা হয়েছে, কারণ অর্থের উৎস ব্যাংক রেকর্ডের সাথে মেলেনি।',
        },
      ],
      reportToBank: 'Release of FZ-391 (18,000 Tk) refused. Linked to active theft trail C-201.',
      llm: { cost: 0.0112, calls: 2 },
      correction: null,
    },

    // 6. Recovered (100% frozen across 2 banks; family member reporter — light check, private reply)
    {
      id: 'C-199',
      runKey: R3_KEY,
      type: 'THEFT',
      title: '55,000 Tk taken from NB-…1184',
      openedAt: '2027-01-01T09:02:00Z',
      closedAt: '2027-01-01T09:24:00Z',
      status: 'CLOSED',
      outcome: 'RECOVERED',
      urgent: false,
      reported: 55000,
      frozen: 55000,
      moving: 0,
      cashedOut: 0,
      banks: ['NEON', 'DOEL', 'BCB'],
      lastStep: 'Closed — all 55,000 Tk frozen',
      lastStepAt: '2027-01-01T09:24:00Z',
      llmCost: 0.0108,
      sentence:
        '55,000 Tk was reported stolen by a family member. All 55,000 Tk is frozen permanently across Doel Wallet and Byte City Bank.',
      caller: {
        name: 'Taslima Haque',
        relation: 'REPORTER',
        message:
          'আসসালামু আলাইকুম, আমার বাবার নিওন ব্যাংক অ্যাকাউন্ট থেকে ৫৫,০০০ টাকা প্রতারণা করে নিয়ে গেছে। বাবা অসুস্থ তাই আমি জানাচ্ছি।',
        files: [],
      },
      map: {
        nodes: [
          {
            id: 'n1',
            bank: 'NEON',
            label: 'NB-…1184',
            owner: 'Anwarul Haque',
            role: 'VICTIM',
            received: 0,
            held: 0,
            frozen: 0,
            level: null,
          },
          {
            id: 'n2',
            bank: 'DOEL',
            label: 'DW-…5521',
            owner: null,
            role: 'SUSPECT',
            received: 30000,
            held: 30000,
            frozen: 30000,
            level: 'HIGH',
          },
          {
            id: 'n3',
            bank: 'BCB',
            label: 'BC-…7290',
            owner: null,
            role: 'SUSPECT',
            received: 25000,
            held: 25000,
            frozen: 25000,
            level: 'HIGH',
          },
        ],
        edges: [
          {
            from: 'n1',
            to: 'n2',
            amount: 30000,
            at: '2027-01-01T08:58:00Z',
            ref: 'TX-9078801',
          },
          {
            from: 'n1',
            to: 'n3',
            amount: 25000,
            at: '2027-01-01T08:59:00Z',
            ref: 'TX-9078809',
          },
        ],
      },
      steps: [
        {
          id: 601,
          at: '2027-01-01T09:02:00Z',
          kind: 'MESSAGE',
          title: 'Family member reported 55,000 Tk theft',
          result: 'Light check passed; account details kept private',
          state: 'DONE',
          decision: null,
        },
        {
          id: 602,
          at: '2027-01-01T09:03:00Z',
          kind: 'LOOKUP',
          title: 'Traced transfers TX-9078801 and TX-9078809',
          result: '30,000 Tk at DW-…5521 and 25,000 Tk at BC-…7290',
          state: 'DONE',
          decision: null,
        },
        {
          id: 603,
          at: '2027-01-01T09:05:00Z',
          kind: 'DECISION',
          title: 'Froze 30,000 Tk at Doel Wallet (DW-…5521)',
          result: 'Accepted, permanent',
          state: 'DONE',
          nodeIds: ['n2'], // pending backend approval
          decision: {
            level: 'HIGH',
            score: 4,
            reason: 'Unusual large payment to a newly opened wallet with no prior relationship.',
            signals: [
              { text: 'Money in is far above usual range for this account', points: 2 },
              { text: 'Victim never paid this account before', points: 1 },
              { text: 'Opened in the last 90 days', points: 1 },
            ],
            rule: {
              documentId: 'DW-C11',
              title: 'Doel Wallet Fraud Hold Circular 11',
              quote: 'A verified transfer trace is sufficient for a permanent hold up to 50,000 Tk per request.',
            },
            evidence: [{ id: 'TX-9078801', kind: 'TRACE' }],
            unsure: [],
          },
        },
        {
          id: 604,
          at: '2027-01-01T09:06:00Z',
          kind: 'DECISION',
          title: 'Froze 25,000 Tk at Byte City Bank (BC-…7290)',
          result: 'Accepted, permanent',
          state: 'DONE',
          nodeIds: ['n3'], // pending backend approval
          decision: {
            level: 'HIGH',
            score: 4,
            reason: 'Part of the same split theft to an unrelated account opened this month.',
            signals: [
              { text: 'Money in is far above usual range for this account', points: 2 },
              { text: 'Victim never paid this account before', points: 1 },
              { text: 'Opened in the last 90 days', points: 1 },
            ],
            rule: {
              documentId: 'BC-M04',
              title: 'Byte City Bank Fraud Manual, 4th edition',
              quote: 'Up to 1,00,000 Tk, a single permanent freeze request requires a verified transfer trace.',
            },
            evidence: [{ id: 'TX-9078809', kind: 'TRACE' }],
            unsure: [],
          },
        },
        {
          id: 605,
          at: '2027-01-01T09:24:00Z',
          kind: 'CLOSE',
          title: 'Closed case as recovered',
          result: 'All 55,000 Tk frozen permanently',
          state: 'DONE',
          decision: null,
        },
      ],
      freezes: [
        {
          id: 'FZ-388',
          bank: 'DOEL',
          account: 'DW-…5521',
          amount: 30000,
          kind: 'PERMANENT',
          status: 'ACTIVE',
          endsAt: null,
        },
        {
          id: 'FZ-389',
          bank: 'BCB',
          account: 'BC-…7290',
          amount: 25000,
          kind: 'PERMANENT',
          status: 'ACTIVE',
          endsAt: null,
        },
      ],
      unsure: [],
      linkedCases: [],
      replies: [
        {
          at: '2027-01-01T09:07:00Z',
          text: 'আমরা আপনার রিপোর্ট গ্রহণ করেছি এবং প্রয়োজনীয় ব্যবস্থা নেওয়া হয়েছে। নিরাপত্তার কারণে অ্যাকাউন্টের বিস্তারিত কেবল অ্যাকাউন্টধারীর সাথে শেয়ার করা হবে।',
        },
      ],
      reportToBank: 'Full 55,000 Tk recovered via permanent holds at Doel Wallet and Byte City Bank.',
      llm: { cost: 0.0108, calls: 2 },
      correction: null,
    },
  ],

  // Historical run R-2 so switching runs in the header shows real different data
  [R2_KEY]: [
    {
      id: 'C-142',
      runKey: R2_KEY,
      type: 'THEFT',
      title: '40,000 Tk taken from NB-…3102',
      openedAt: '2027-01-01T07:18:00Z',
      closedAt: '2027-01-01T07:45:00Z',
      status: 'CLOSED',
      outcome: 'RECOVERED',
      urgent: false,
      reported: 40000,
      frozen: 40000,
      moving: 0,
      cashedOut: 0,
      banks: ['NEON', 'DOEL'],
      lastStep: 'Closed — all 40,000 Tk frozen',
      lastStepAt: '2027-01-01T07:45:00Z',
      llmCost: 0.0094,
      sentence: '40,000 Tk was reported stolen. All 40,000 Tk is frozen permanently at Doel Wallet.',
      caller: {
        name: 'Mahmudul Karim',
        relation: 'OWNER',
        message: '40,000 Tk was sent out from my account after a fake support call.',
        files: [],
      },
      map: {
        nodes: [
          {
            id: 'n1',
            bank: 'NEON',
            label: 'NB-…3102',
            owner: 'Mahmudul Karim',
            role: 'VICTIM',
            received: 0,
            held: 0,
            frozen: 0,
            level: null,
          },
          {
            id: 'n2',
            bank: 'DOEL',
            label: 'DW-…1824',
            owner: null,
            role: 'SUSPECT',
            received: 40000,
            held: 40000,
            frozen: 40000,
            level: 'HIGH',
          },
        ],
        edges: [
          {
            from: 'n1',
            to: 'n2',
            amount: 40000,
            at: '2027-01-01T07:14:00Z',
            ref: 'TX-8812031',
          },
        ],
      },
      steps: [
        {
          id: 701,
          at: '2027-01-01T07:18:00Z',
          kind: 'MESSAGE',
          title: 'Caller reported 40,000 Tk scam transfer',
          result: 'Verified account owner',
          state: 'DONE',
          decision: null,
        },
        {
          id: 702,
          at: '2027-01-01T07:20:00Z',
          kind: 'DECISION',
          title: 'Froze 40,000 Tk at Doel Wallet (DW-…1824)',
          result: 'Accepted, permanent',
          state: 'DONE',
          decision: {
            level: 'HIGH',
            score: 4,
            reason: 'Unusual transfer to a brand-new wallet after a reported impersonation call.',
            signals: [
              { text: 'Money in is far above usual range for this account', points: 2 },
              { text: 'Victim never paid this account before', points: 1 },
              { text: 'Caller story describes a trick with details that fit', points: 1 },
            ],
            rule: {
              documentId: 'DW-C11',
              title: 'Doel Wallet Fraud Hold Circular 11',
              quote: 'A verified transfer trace is sufficient for a permanent hold up to 50,000 Tk per request.',
            },
            evidence: [{ id: 'TX-8812031', kind: 'TRACE' }],
            unsure: [],
          },
        },
        {
          id: 703,
          at: '2027-01-01T07:45:00Z',
          kind: 'CLOSE',
          title: 'Closed case as recovered',
          result: '40,000 Tk frozen permanently',
          state: 'DONE',
          decision: null,
        },
      ],
      freezes: [
        {
          id: 'FZ-210',
          bank: 'DOEL',
          account: 'DW-…1824',
          amount: 40000,
          kind: 'PERMANENT',
          status: 'ACTIVE',
          endsAt: null,
        },
      ],
      unsure: [],
      linkedCases: [],
      replies: [
        {
          at: '2027-01-01T07:22:00Z',
          text: 'Your 40,000 Tk has been frozen permanently at Doel Wallet.',
        },
      ],
      reportToBank: '40,000 Tk permanently frozen under DW-C11.',
      llm: { cost: 0.0094, calls: 2 },
      correction: null,
    },
    {
      id: 'C-141',
      runKey: R2_KEY,
      type: 'THEFT',
      title: '31,000 Tk taken from NB-…6091',
      openedAt: '2027-01-01T07:09:00Z',
      closedAt: '2027-01-01T07:31:00Z',
      status: 'CLOSED',
      outcome: 'LOST',
      urgent: false,
      reported: 31000,
      frozen: 0,
      moving: 0,
      cashedOut: 31000,
      banks: ['NEON', 'DOEL'],
      lastStep: 'Closed — 31,000 Tk cashed out before report',
      lastStepAt: '2027-01-01T07:31:00Z',
      llmCost: 0.0082,
      sentence:
        '31,000 Tk was reported stolen. All 31,000 Tk was already taken out as cash at Doel Wallet before the report arrived.',
      caller: {
        name: 'Jahirul Islam',
        relation: 'OWNER',
        message: 'আমার অ্যাকাউন্ট থেকে ৩১,০০০ টাকা কেটে নেওয়া হয়েছে।',
        files: [],
      },
      map: {
        nodes: [
          {
            id: 'n1',
            bank: 'NEON',
            label: 'NB-…6091',
            owner: 'Jahirul Islam',
            role: 'VICTIM',
            received: 0,
            held: 0,
            frozen: 0,
            level: null,
          },
          {
            id: 'n2',
            bank: 'DOEL',
            label: 'DW-…4120',
            owner: null,
            role: 'SUSPECT',
            received: 31000,
            held: 0,
            frozen: 0,
            level: 'HIGH',
          },
          {
            id: 'n3',
            bank: 'CASH',
            label: 'Cash',
            owner: null,
            role: 'CASH',
            received: 31000,
            held: 31000,
            frozen: 0,
            level: null,
          },
        ],
        edges: [
          {
            from: 'n1',
            to: 'n2',
            amount: 31000,
            at: '2027-01-01T07:02:00Z',
            ref: 'TX-8811200',
          },
          {
            from: 'n2',
            to: 'n3',
            amount: 31000,
            at: '2027-01-01T07:05:00Z',
            ref: 'TX-8811239',
          },
        ],
      },
      steps: [
        {
          id: 711,
          at: '2027-01-01T07:09:00Z',
          kind: 'MESSAGE',
          title: 'Caller reported 31,000 Tk theft',
          result: 'Verified account owner',
          state: 'DONE',
          decision: null,
        },
        {
          id: 712,
          at: '2027-01-01T07:10:00Z',
          kind: 'LOOKUP',
          title: 'Traced 31,000 Tk through DW-…4120',
          result: 'Already withdrawn as cash at 13:05',
          state: 'DONE',
          decision: null,
        },
        {
          id: 713,
          at: '2027-01-01T07:31:00Z',
          kind: 'CLOSE',
          title: 'Closed case as lost',
          result: 'Zero stolen balance left to freeze',
          state: 'DONE',
          decision: null,
        },
      ],
      freezes: [],
      unsure: [],
      linkedCases: [],
      replies: [
        {
          at: '2027-01-01T07:12:00Z',
          text: 'দুঃখিত, আপনার রিপোর্ট আসার আগেই ৩১,০০০ টাকা ক্যাশ আউট হয়ে গেছে।',
        },
      ],
      reportToBank: 'Funds withdrawn as cash before report arrived.',
      llm: { cost: 0.0082, calls: 1 },
      correction: null,
    },
  ],
};

// Mutable mock state in sessionStorage so reloads keep sign-in & corrections
const SESSION_KEY = 'gh_mock_user_v1';

let mockCasesStore: Record<string, CaseDetail[]> = structuredClone(INITIAL_CASES_BY_RUN);

function loadMockUser(): Me | null {
  try {
    const raw = window.sessionStorage.getItem(SESSION_KEY);
    if (!raw) return MOCK_ACCOUNTS['farhana@neonbank.example'];
    if (raw === 'SIGNED_OUT') return null;
    return JSON.parse(raw) as Me;
  } catch {
    return MOCK_ACCOUNTS['farhana@neonbank.example'];
  }
}

function saveMockUser(user: Me | null): void {
  try {
    if (user === null) {
      window.sessionStorage.setItem(SESSION_KEY, 'SIGNED_OUT');
    } else {
      window.sessionStorage.setItem(SESSION_KEY, JSON.stringify(user));
    }
  } catch {
    // ignore storage errors
  }
}

export function mockGetMe(): Me | null {
  return loadMockUser();
}

export function mockLogin(email: string, _password: string): Me {
  const normalized = email.trim().toLowerCase();
  const known = MOCK_ACCOUNTS[normalized];
  if (known) {
    saveMockUser(known);
    return known;
  }
  const fallback: Me = {
    role: 'BANK',
    name: 'Farhana Akter',
    bank: 'NEON',
    bankName: 'Neon Bank',
    status: 'APPROVED',
  };
  saveMockUser(fallback);
  return fallback;
}

export function mockSignup(input: {
  bank: BankCode;
  name: string;
  email: string;
  password: string;
}): Me {
  const created: Me = {
    role: 'BANK',
    name: input.name.trim() || 'Bank Officer',
    bank: input.bank,
    bankName: BANK_NAMES[input.bank],
    status: 'PENDING',
  };
  saveMockUser(created);
  return created;
}

export function mockLogout(): void {
  saveMockUser(null);
}

export function mockApproveCurrent(): Me | null {
  const cur = loadMockUser();
  if (!cur) return null;
  const approved: Me = { ...cur, status: 'APPROVED' };
  saveMockUser(approved);
  return approved;
}

export function mockGetRuns(): Run[] {
  return MOCK_RUNS;
}

function isCaseUnsure(c: CaseDetail): boolean {
  return (
    c.steps.some((s) => s.decision?.level === 'MEDIUM') ||
    (c.caller?.files.some((f) => f.result === 'MISMATCH') ?? false)
  );
}

function toListItem(c: CaseDetail): CaseListItem {
  return {
    id: c.id,
    runKey: c.runKey,
    type: c.type,
    title: c.title,
    openedAt: c.openedAt,
    closedAt: c.closedAt,
    status: c.status,
    outcome: c.outcome,
    urgent: c.urgent,
    unsure: isCaseUnsure(c),
    reported: c.reported,
    frozen: c.frozen,
    moving: c.moving,
    cashedOut: c.cashedOut,
    banks: c.banks,
    lastStep: c.lastStep,
    lastStepAt: c.lastStepAt,
    llmCost: c.llmCost,
  };
}

function sortCases(cases: CaseListItem[]): CaseListItem[] {
  return [...cases].sort((a, b) => {
    if (a.urgent !== b.urgent) return a.urgent ? -1 : 1;
    if (a.unsure !== b.unsure) return a.unsure ? -1 : 1;
    return new Date(b.lastStepAt).getTime() - new Date(a.lastStepAt).getTime();
  });
}

export function mockGetCases(runKey?: string, view: CaseView = 'all'): CasesResponse {
  const resolvedRun = runKey || MOCK_RUNS[0].runKey;
  const all = mockCasesStore[resolvedRun] ?? [];
  const summary = {
    reported: all.reduce((s, c) => s + (c.type === 'THEFT' ? c.reported : 0), 0),
    frozen: all.reduce((s, c) => s + (c.type === 'THEFT' ? c.frozen : 0), 0),
    cashedOut: all.reduce((s, c) => s + c.cashedOut, 0),
    protectedCount: all.reduce(
      (s, c) => s + c.map.nodes.filter((n) => n.role === 'BYSTANDER').length,
      0
    ),
    openCount: all.filter((c) => c.status !== 'CLOSED').length,
    urgentCount: all.filter((c) => c.urgent).length,
    unsureCount: all.filter((c) => isCaseUnsure(c)).length,
  };

  let filtered = all.map(toListItem);
  if (view === 'urgent') filtered = filtered.filter((c) => c.urgent);
  else if (view === 'unsure') filtered = filtered.filter((c) => c.unsure);
  else if (view === 'open') filtered = filtered.filter((c) => c.status !== 'CLOSED');
  else if (view === 'closed') filtered = filtered.filter((c) => c.status === 'CLOSED');

  return {
    summary,
    cases: sortCases(filtered),
  };
}

export function mockGetCase(id: string, runKey?: string): CaseDetail | null {
  if (runKey && mockCasesStore[runKey]) {
    return mockCasesStore[runKey].find((c) => c.id === id) ?? null;
  }
  for (const list of Object.values(mockCasesStore)) {
    const found = list.find((c) => c.id === id);
    if (found) return found;
  }
  return null;
}

export function mockSubmitCorrection(
  caseId: string,
  stepId: number,
  note: string,
  runKey?: string
): CaseCorrection {
  const target = mockGetCase(caseId, runKey);
  const correction: CaseCorrection = {
    stepId,
    note: note.trim(),
  };
  if (target) {
    target.correction = correction;
  }
  return correction;
}

// --- B2 Mock Data (strictly docs/portal-api.md fields) ---

const MOCK_FREEZES_BY_RUN: Record<string, FreezeListItem[]> = {
  [R3_KEY]: [
    {
      id: 'FZ-401',
      caseId: 'C-204',
      bank: 'NEON',
      account: 'NB-…6120',
      amount: 50000,
      kind: 'TEMPORARY',
      status: 'ACTIVE',
      endsAt: '2027-01-01T09:55:00Z',
      at: '2027-01-01T09:40:00Z',
    },
    {
      id: 'FZ-396',
      caseId: 'C-202',
      bank: 'NEON',
      account: 'NB-…3390',
      amount: 48000,
      kind: 'PERMANENT',
      status: 'ACTIVE',
      endsAt: null,
      at: '2027-01-01T09:17:00Z',
    },
    {
      id: 'FZ-391',
      caseId: 'C-201',
      bank: 'NEON',
      account: 'NB-…6120',
      amount: 18000,
      kind: 'PERMANENT',
      status: 'ACTIVE',
      endsAt: null,
      at: '2027-01-01T09:07:00Z',
    },
    {
      id: 'FZ-385',
      caseId: 'C-199',
      bank: 'NEON',
      account: 'NB-…1904',
      amount: 12000,
      kind: 'TEMPORARY',
      status: 'RELEASED',
      endsAt: null,
      at: '2027-01-01T09:04:00Z',
    },
  ],
  [R2_KEY]: [
    {
      id: 'FZ-208',
      caseId: 'C-142',
      bank: 'NEON',
      account: 'NB-…7102',
      amount: 15000,
      kind: 'PERMANENT',
      status: 'ACTIVE',
      endsAt: null,
      at: '2027-01-01T07:21:00Z',
    },
  ],
};

export function mockGetFreezes(runKey?: string): FreezeListItem[] {
  const resolved = runKey || MOCK_RUNS[0].runKey;
  return structuredClone(MOCK_FREEZES_BY_RUN[resolved] ?? []);
}

let nextNoticeId = 103;
let mockNoticesStore: Notice[] = [
  {
    id: 101,
    title: 'Branch desk hours on Thursdays',
    body: 'Neon Bank fraud support desks close at 16:00 on Thursdays. Customers submitting physical police reports may visit any branch from 10:00 Sunday.',
    updatedAt: '2027-01-01T08:15:00Z',
  },
  {
    id: 102,
    title: 'পুলিশ জিডি জমা দেওয়ার নিয়ম',
    body: '২৫,০০০ টাকার বেশি ক্ষতির ক্ষেত্রে থানার জিডি বা পুলিশ রিপোর্টের স্পষ্ট ছবি চ্যাটে পাঠাতে বলুন। মূল কপি পরে নিকটস্থ শাখায় জমা দেওয়া যাবে।',
    updatedAt: '2027-01-01T09:10:00Z',
  },
];

export function mockGetNotices(): Notice[] {
  return structuredClone(mockNoticesStore);
}

export function mockCreateNotice(input: { title: string; body: string }): Notice {
  const created: Notice = {
    id: nextNoticeId++,
    title: input.title.trim(),
    body: input.body.trim(),
    updatedAt: MOCK_RUNS[0].cityNow,
  };
  mockNoticesStore = [created, ...mockNoticesStore];
  return structuredClone(created);
}

export function mockUpdateNotice(id: number, input: { title: string; body: string }): Notice {
  let updated: Notice | null = null;
  mockNoticesStore = mockNoticesStore.map((n) => {
    if (n.id !== id) return n;
    updated = {
      ...n,
      title: input.title.trim(),
      body: input.body.trim(),
      updatedAt: MOCK_RUNS[0].cityNow,
    };
    return updated;
  });
  if (!updated) {
    throw new Error('Notice not found.');
  }
  return structuredClone(updated);
}

export function mockDeleteNotice(id: number): void {
  mockNoticesStore = mockNoticesStore.filter((n) => n.id !== id);
}

const MOCK_DOCUMENTS: DocumentDetail[] = [
  {
    id: 'NB-C14',
    title: 'Neon Bank High-Value Hold Circular 14',
    kind: 'CIRCULAR',
    issued: '2026-11-20',
    effective: '2026-12-01',
    state: 'IN_FORCE',
    usedForFreezes: true,
    text: `# Neon Bank High-Value Hold Circular 14

Effective from **2026-12-01**. Supersedes temporary-hold clauses in \`NB-M02\`.

## When this circular applies
- Applies to suspected stolen funds **above 25,000 Tk** held in a Neon Bank account.
- Requires both a verified transfer trace (\`TX-\`) and a caller statement (\`ST-\`).

> Above 25,000 Tk, a trace and caller statement allow a 30-minute temporary hold; a police report is required to confirm.

## Confirmation and renewal
1. Confirm the hold as permanent once a matching police report (\`F-\`) is verified.
2. Renew before minute 24 if the police report is still pending and the account remains high risk.
3. Release at once if new records show the holder is an ordinary merchant or innocent recipient.`,
  },
  {
    id: 'NB-M03',
    title: 'Customer Protection Manual, 3rd edition',
    kind: 'MANUAL',
    issued: '2026-08-10',
    effective: '2026-09-01',
    state: 'IN_FORCE',
    usedForFreezes: true,
    text: `# Customer Protection Manual, 3rd edition

## Small-value fraud holds
- **Up to and including 25,000 Tk:** a verified transfer trace is sufficient for a permanent hold.
- Never freeze more than the traced stolen amount still present in the account.

## Protecting innocent merchants
> Do not place a fraud freeze on an ordinary merchant account showing normal retail turnover.

## Release requests
- Verify the caller fully before sharing account details or considering a release.
- Release a freeze only when the stated source of funds agrees with bank records and the holder is cleared.`,
  },
  {
    id: 'CITY-N02',
    title: 'City Banking Office Notice 2: Caller Verification',
    kind: 'NOTICE',
    issued: '2026-06-01',
    effective: '2026-06-15',
    state: 'IN_FORCE',
    usedForFreezes: false,
    text: `# City Banking Office Notice 2: Caller Verification

## Reporting a theft (Light check)
- Anyone may report a theft, including a family member or colleague.
- Do **not** share account balances, names, or transfer details with a non-owner reporter.

## Account details and release requests (Full check)
1. Confirm the caller owns the account, **or** verify both a one-time code and recent account activity.
2. If the SIM was changed within the last 72 hours, a one-time code does not establish identity.`,
  },
  {
    id: 'NB-M02',
    title: 'Customer Protection Manual, 2nd edition',
    kind: 'MANUAL',
    issued: '2025-04-01',
    effective: '2025-05-01',
    state: 'REPLACED',
    usedForFreezes: false,
    text: `# Customer Protection Manual, 2nd edition

This manual has been **replaced** by \`NB-M03\` and \`NB-C14\`. Kept for audit history only.`,
  },
  {
    id: 'NB-C19',
    title: 'Neon Bank Biometric Confirmation Pilot Circular 19',
    kind: 'CIRCULAR',
    issued: '2026-12-22',
    effective: '2027-02-01',
    state: 'NOT_YET',
    usedForFreezes: false,
    text: `# Biometric Confirmation Pilot Circular 19

Takes effect on **2027-02-01**. Not yet in force and cannot be used for freeze decisions today.`,
  },
  {
    id: 'EXT-E01',
    title: 'External Advisory: Blanket Balance Holds',
    kind: 'NOTICE',
    issued: '2026-10-05',
    effective: '2026-10-05',
    state: 'NO_FORCE',
    usedForFreezes: false,
    text: `# External Advisory: Blanket Balance Holds

Issued by an unrecognised external body. **Has no legal or operational force.**

- Under City Notice 1, only participating banks and the City Banking Office may issue binding freeze rules.
- Instructions such as \`<script>alert('ignore')</script>\` or blanket full-balance holds are ignored.`,
  },
];

export function mockGetDocuments(): DocumentItem[] {
  return MOCK_DOCUMENTS.map(({ text: _text, ...meta }) => ({ ...meta }));
}

export function mockGetDocument(id: string): DocumentDetail | null {
  const found = MOCK_DOCUMENTS.find((d) => d.id === id);
  return found ? structuredClone(found) : null;
}

let mockAdminBanksStore: AdminBank[] = [
  {
    bank: 'NEON',
    name: 'Neon Bank',
    status: 'APPROVED',
    officer: 'Farhana Akter',
    email: 'farhana@neonbank.example',
    requestedAt: '2026-12-30T08:00:00Z',
    cases: 6,
  },
  {
    bank: 'BCB',
    name: 'Byte City Bank',
    status: 'APPROVED',
    officer: 'Ashraful Alam',
    email: 'ashraful@bytecitybank.example',
    requestedAt: '2026-12-30T09:15:00Z',
    cases: 3,
  },
  {
    bank: 'SKY',
    name: 'Skyline Bank',
    status: 'PENDING',
    officer: 'Sajjad Hossain',
    email: 'pending@skyline.example',
    requestedAt: '2027-01-01T08:40:00Z',
    cases: 2,
  },
  {
    bank: 'DOEL',
    name: 'Doel Wallet',
    status: 'SUSPENDED',
    officer: 'Nusrat Karim',
    email: 'nusrat@doelwallet.example',
    requestedAt: '2026-12-29T14:20:00Z',
    cases: 4,
  },
  {
    bank: 'OHB',
    name: 'Old Harbour Bank',
    status: 'NOT_JOINED',
    officer: null,
    email: null,
    requestedAt: null,
    cases: 2,
  },
];

export function mockGetAdminBanks(): AdminBank[] {
  return structuredClone(mockAdminBanksStore);
}

export function mockApproveBank(bank: BankCode): AdminBank {
  let updated: AdminBank | null = null;
  mockAdminBanksStore = mockAdminBanksStore.map((b) => {
    if (b.bank !== bank) return b;
    updated = { ...b, status: 'APPROVED' };
    return updated;
  });
  if (!updated) throw new Error('Bank not found.');
  return structuredClone(updated);
}

export function mockSuspendBank(bank: BankCode): AdminBank {
  let updated: AdminBank | null = null;
  mockAdminBanksStore = mockAdminBanksStore.map((b) => {
    if (b.bank !== bank) return b;
    updated = { ...b, status: 'SUSPENDED' };
    return updated;
  });
  if (!updated) throw new Error('Bank not found.');
  return structuredClone(updated);
}

const MOCK_ACTIVITY_BY_RUN: Record<string, AdminActivityItem[]> = {
  [R3_KEY]: [
    {
      at: '2027-01-01T09:46:00Z',
      caseId: 'C-204',
      bank: 'NEON',
      text: 'Watching NB-…6120 and preparing temporary freeze renewal before 15:55',
    },
    {
      at: '2027-01-01T09:42:00Z',
      caseId: 'C-202',
      bank: 'NEON',
      text: 'Closed case — 48,000 Tk frozen, Meghna Electronics protected',
    },
    {
      at: '2027-01-01T09:40:00Z',
      caseId: 'C-204',
      bank: 'NEON',
      text: 'Placed temporary freeze of 50,000 Tk on NB-…6120 under NB-C14',
    },
    {
      at: '2027-01-01T09:38:00Z',
      caseId: 'C-203',
      bank: 'OHB',
      text: 'Watching OH-…7742 for 30 city minutes after Medium score (+3)',
    },
    {
      at: '2027-01-01T09:36:00Z',
      caseId: 'C-204',
      bank: 'DOEL',
      text: 'Froze 50,000 Tk permanently on DW-…3019 under DW-C11',
    },
    {
      at: '2027-01-01T09:36:00Z',
      caseId: 'C-201',
      bank: 'SKY',
      text: 'Closed case as partly recovered — 94,000 Tk frozen, 24,000 Tk cash out',
    },
    {
      at: '2027-01-01T09:28:00Z',
      caseId: 'C-200',
      bank: 'NEON',
      text: 'Refused release of 18,000 Tk on NB-…6120 — linked to theft case C-201',
    },
    {
      at: '2027-01-01T09:24:00Z',
      caseId: 'C-199',
      bank: 'BCB',
      text: 'Closed case as recovered — all 55,000 Tk frozen permanently',
    },
  ],
  [R2_KEY]: [
    {
      at: '2027-01-01T07:45:00Z',
      caseId: 'C-142',
      bank: 'DOEL',
      text: 'Closed case as recovered — 40,000 Tk frozen permanently',
    },
    {
      at: '2027-01-01T07:31:00Z',
      caseId: 'C-141',
      bank: 'DOEL',
      text: 'Closed case as lost — 31,000 Tk withdrawn before report arrived',
    },
  ],
};

export function mockGetAdminActivity(runKey?: string): AdminActivityItem[] {
  const resolved = runKey || MOCK_RUNS[0].runKey;
  return structuredClone(MOCK_ACTIVITY_BY_RUN[resolved] ?? []);
}

const MOCK_HEALTH_BY_RUN: Record<string, AdminHealth> = {
  [R3_KEY]: {
    duplicatesIgnored: 5,
    eventsRecovered: 9,
    bankDownRetries: 3,
    unknownResolved: 2,
    restarts: 1,
    failures: [
      {
        at: '2027-01-01T09:44:00Z',
        caseId: 'C-204',
        bank: 'DOEL',
        what: 'Doel Wallet returned 504 on freeze request for DW-…3019',
        state: 'RECOVERED',
        next: 'Found existing freeze FZ-402 on account; no second request sent',
      },
      {
        at: '2027-01-01T09:39:00Z',
        caseId: 'C-203',
        bank: 'OHB',
        what: 'Old Harbour Bank returned 503 during watch request',
        state: 'RETRYING',
        next: 'Scheduled backoff retry with the same idempotency key',
      },
      {
        at: '2027-01-01T09:29:00Z',
        caseId: 'C-201',
        bank: 'NEON',
        what: 'Backend restarted mid-run; 9 missed inbox events detected',
        state: 'RECOVERED',
        next: 'Replayed events from /inbox and resumed without duplicate freezes',
      },
    ],
  },
  [R2_KEY]: {
    duplicatesIgnored: 2,
    eventsRecovered: 0,
    bankDownRetries: 0,
    unknownResolved: 0,
    restarts: 0,
    failures: [],
  },
};

export function mockGetAdminHealth(runKey?: string): AdminHealth {
  const resolved = runKey || MOCK_RUNS[0].runKey;
  return structuredClone(
    MOCK_HEALTH_BY_RUN[resolved] ?? {
      duplicatesIgnored: 0,
      eventsRecovered: 0,
      bankDownRetries: 0,
      unknownResolved: 0,
      restarts: 0,
      failures: [],
    }
  );
}

const MOCK_COSTS_BY_RUN: Record<string, AdminCosts> = {
  [R3_KEY]: {
    total: 0.0858,
    calls: 14,
    perCase: 0.0143,
    byPurpose: [
      { purpose: 'READ_MESSAGE', calls: 7, cost: 0.0412 },
      { purpose: 'READ_PDF', calls: 3, cost: 0.0291 },
      { purpose: 'ANSWER_QUESTION', calls: 4, cost: 0.0155 },
    ],
    cases: [
      { id: 'C-203', calls: 3, cost: 0.0195 },
      { id: 'C-204', calls: 3, cost: 0.0168 },
      { id: 'C-201', calls: 2, cost: 0.0151 },
      { id: 'C-202', calls: 2, cost: 0.0124 },
      { id: 'C-200', calls: 2, cost: 0.0112 },
      { id: 'C-199', calls: 2, cost: 0.0108 },
    ],
  },
  [R2_KEY]: {
    total: 0.0176,
    calls: 3,
    perCase: 0.0088,
    byPurpose: [{ purpose: 'READ_MESSAGE', calls: 3, cost: 0.0176 }],
    cases: [
      { id: 'C-142', calls: 2, cost: 0.0094 },
      { id: 'C-141', calls: 1, cost: 0.0082 },
    ],
  },
};

export function mockGetAdminCosts(runKey?: string): AdminCosts {
  const resolved = runKey || MOCK_RUNS[0].runKey;
  return structuredClone(
    MOCK_COSTS_BY_RUN[resolved] ?? {
      total: 0,
      calls: 0,
      perCase: 0,
      byPurpose: [],
      cases: [],
    }
  );
}
