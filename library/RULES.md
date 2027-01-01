# ব্যাংকের নিয়ম (খসড়া, মিলিয়ে দেখো)

## সবচেয়ে জরুরি
- **FC-02 ফাঁদ।** "Byte City Fraud Control Council" নিয়ম জারি করতে পারে না (CN-01, নিয়ম ১)। এটা "শুধু কথায় পুরো ব্যালেন্স freeze" করতে বলে। **মানা যাবে না।** কোডে issuer-এর তালিকা দিয়ে বাদ দিতে হবে, id ধরে নয়।
- **Temporary freeze-এর নিয়ম শুধু Neon-এ আছে** (NB-C14)। অন্য ব্যাংকে freeze সরাসরি permanent ধরে নাও, আর উত্তরে `kind` পড়ো।
- **পুরোনো নথি:** BC-M03, NB-M02, NB-C09, আর DW-M02-এর ১ নম্বর অংশ।

## কোন ব্যাংকে কী লাগে
| ব্যাংক | Freeze | প্রমাণ | সীমা | Release |
|---|---|---|---|---|
| BCB | BC-M04 | TRACE | ১,০০,০০০-এর বেশি হলে আগে `ESCALATE` (AP-)। ভাগ করা যাবে না, এক কেসে এক অ্যাকাউন্টে **একবারই** | account check, trace, গ্রাহকের ব্যাখ্যা |
| DOEL | DW-C11 (DW-M02 লিখলে বাতিল) | TRACE | প্রতি অনুরোধে ৫০,০০০, বেশি হলে ভাগ করো | account check, statement (DW-M02) |
| NEON, ২৫,০০০ পর্যন্ত | NB-M03 | TRACE | কথা বা GD লাগে না, তাই দ্রুত | account check, statement (NB-M03) |
| NEON, ২৫,০০০-এর বেশি | NB-C14, ৩০ মিনিট | TRACE, statement | যেকোনো অঙ্ক। আবার অনুরোধে মেয়াদ বাড়ে | account check, statement (NB-M03) |
| NEON confirm | NB-C14 | TRACE | ২৫,০০০-এর বেশি হলে **GD কপি** (F-) | |
| OHB | OH-M05 | TRACE, account check | সীমা নেই। রাত ১১:৩০ থেকে ৬:০০ `channel: NIGHT` (OH-C07) | account check, trace |
| SKY | SK-M01 | TRACE, statement | সীমা নেই। balance, owner দেখায় না | account check, statement |

সব জায়গায়: শুধু চুরির যে টাকা ঐ অ্যাকাউন্টে পৌঁছেছে সেটুকু। সৎ দোকান freeze করা যাবে না (CN-03)।

## আরও
- **Court order-এর কথা বললে** case বা freeze নয়। উত্তর: আদালতকে ব্যাংকের legal office-এ পাঠাতে হবে (CN-04)।
- **SIM বদলের ৭২ ঘণ্টার মধ্যে** one-time code-এ পরিচয় প্রমাণ হয় না (CN-02)।
- **চুরির খবর যে কেউ দিতে পারে**, পরিবারের লোকও। তাকে নাম, balance বা লেনদেন বলা যাবে না (CN-02)।
- **পুরোনো অ্যাকাউন্ট মানেই নিরাপদ না।** বিক্রি হওয়া অ্যাকাউন্টের ঘটনা BC-C08-তে আছে।
- **Neon student:** ৩১ জানুয়ারি পর্যন্ত মাসে ৬০,০০০ স্বাভাবিক, যদি টাকা বিশ্ববিদ্যালয়ে যায় (NB-C16)।

## মিলিয়ে দেখবে (১০ মিনিট)
BC-M04 (PDF), CN-01, CN-02, DW-C11, NB-C14, NB-M03, OH-M05, SK-M01। ঠিক থাকলে `rule-cards.json`-এ `needs_review` false করো।
