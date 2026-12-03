import { ProposalEditor } from "@/features/proposals/proposal-editor";

export const metadata = { title: "Proposal" };

export default async function ProposalPage({ params }: PageProps<"/[locale]/proposals/[id]">) {
  const { id } = await params;
  return <ProposalEditor id={id} />;
}
