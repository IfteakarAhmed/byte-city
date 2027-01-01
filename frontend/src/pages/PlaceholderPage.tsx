import { Layout } from '../components/Layout';

export function PlaceholderPage({ title, description }: { title: string; description: string }) {
  return (
    <Layout title={title}>
      <section className="empty-box">
        <p>{description}</p>
      </section>
    </Layout>
  );
}
