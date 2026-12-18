"use client";

import { Card } from "antd";
import { QuestionTable } from "@/components/tables/QuestionTable";

export default function QuestionsPage() {
  return (
    <Card>
      <QuestionTable />
    </Card>
  );
}
