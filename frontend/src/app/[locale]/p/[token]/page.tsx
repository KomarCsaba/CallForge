import { PublicProposalView } from "@/features/proposals/public-proposal";

export const metadata = { title: "Proposal", robots: { index: false, follow: false } };

export default async function PublicProposalPage({ params }: PageProps<"/[locale]/p/[token]">) {
  const { token } = await params;
  return <PublicProposalView token={token} />;
}
