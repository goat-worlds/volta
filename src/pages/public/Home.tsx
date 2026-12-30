import { Link } from 'react-router-dom'
import { useStore } from '../../store/StoreContext'
import GenieSelectCover from '../../components/genieselect/GenieSelectCover'
import ExpertisesGrid from '../../components/genieselect/ExpertisesGrid'
import IntentGrid from '../../components/home/IntentGrid'
import MarketShowcase from '../../components/home/MarketShowcase'
import RecruitmentBand from '../../components/home/RecruitmentBand'
import EquipmentCard from '../../components/EquipmentCard'
import HowItWorks from '../../components/HowItWorks'
import WhyVolta from '../../components/WhyVolta'
import VerificationLevels from '../../components/VerificationLevels'
import { CtaBanner, MoreLink, Reveal, Section, SectionActions, SectionCover } from '../../components/site/SiteKit'

/**
 * Accueil.
 *
 * <h2>L'ordre</h2>
 *
 * Le visiteur agit d'abord, il s'informe ensuite. Les huit parcours ouvrent
 * donc la page, et la couverture du groupe vient après : savoir que VOLTA est
 * la vitrine de Génie Sélect intéresse celui qui hésite, pas celui qui cherche
 * une pelle pour lundi — et le second est le plus nombreux.
 *
 * Suivent ce qui est à vendre, ce qui est à louer, l'appel aux techniciens, les
 * six expertises du groupe, puis les garanties. Le Market passe avant le
 * catalogue de location parce que c'est l'entrée qui convertit ; le catalogue
 * avant les garanties parce qu'on montre le stock avant de parler de soi.
 *
 * Ce qui a changé, c'est la forme. Chaque section apportait sa disposition, sa
 * gouttière, sa taille de titre et son fond : on descendait la page en
 * changeant huit fois de mise en page. Toutes passent maintenant par le même
 * vocabulaire (components/site/SiteKit) et les fonds alternent — sombre,
 * blanc, sombre, papier — sans que deux voisines se ressemblent au point de se
 * confondre ni ne s'opposent au point de casser la lecture.
 *
 * Les catégories avaient leur propre section de quatre vignettes à icône,
 * juste sous le catalogue qu'elles filtrent : elles sont devenues des
 * étiquettes dans le chapeau du catalogue, là où elles servent.
 */
export default function Home() {
  const { equipment, categories } = useStore()
  const published = equipment.filter((e) => e.status === 'PUBLISHED')

  // Ni écran de chargement ni écran d'erreur ici : la couverture et le choix
  // d'intention ne dépendent d'aucune donnée du serveur, et les faire attendre
  // — ou disparaître — pour un catalogue absent priverait le visiteur de la
  // seule chose qu'il est venu faire.

  return (
    <>
      {/* Les huit parcours d'abord. La couverture du groupe ouvrait la page :
          elle expliquait de qui VOLTA est la vitrine avant que le visiteur ait
          pu faire ce pour quoi il est venu. Celui qui cherche une pelle pour
          lundi n'a plus un écran de présentation à franchir — il voit les huit
          portes, et prend la sienne. */}
      <IntentGrid heading="h1" cover />

      {/* Le groupe ensuite : qui est derrière la plateforme, et les cinq autres
          expertises qu'on peut lui demander. C'est une réponse à « à qui ai-je
          affaire ? » — une question qui vient après le besoin, pas avant. */}
      <GenieSelectCover heading="h2" />

      <MarketShowcase />

      {published.length > 0 && (
        <Section id="location" tone="muted">
          <SectionCover
            tone="muted"
            label="À louer"
            title="Des engins inspectés, disponibles."
            text="Chaque engin du catalogue a été contrôlé sur place avant publication : état déclaré, heures au compteur, documents vérifiés."
            image="/engins/camion-kamaz.jpeg"
            imageAlt="Camion benne KAMAZ orange chargé de sable, sur une aire de chantier"
            reperes={['Contrôle sur place', 'Documents vérifiés', 'Disponibilité confirmée']}
          />

          {categories.length > 0 && (
            <Reveal className="mt-8">
              <ul className="flex flex-wrap justify-center gap-2">
                {categories.map((cat) => {
                  const count = equipment.filter((e) => e.categoryId === cat.id).length
                  return (
                    <li key={cat.id}>
                      <Link
                        to={`/catalogue?categorie=${cat.id}`}
                        className="inline-flex items-center gap-1.5 rounded-full border border-papier-200 bg-white px-4 py-1.5 text-sm font-semibold text-acier-900 transition hover:border-btp-400 hover:text-btp-700"
                      >
                        {cat.name}
                        <span className="text-xs font-normal text-papier-600">{count}</span>
                      </Link>
                    </li>
                  )
                })}
              </ul>
            </Reveal>
          )}

          <div className="mt-12 grid grid-cols-2 gap-3 sm:gap-5">
            {published.slice(0, 8).map((e, i) => (
              <Reveal key={e.id} delay={(i % 4) * 0.06}>
                <EquipmentCard
                  id={e.id}
                  name={e.name}
                  image={e.photos[0] || '/images/placeholders/equipment.svg'}
                  location={e.location}
                  price={e.pricePerDay}
                  categoryId={e.categoryId}
                  level={e.level as 'BASIC' | 'SILVER' | 'GOLD'}
                />
              </Reveal>
            ))}
          </div>

          <SectionActions>
            <MoreLink to="/catalogue">Voir tous les équipements</MoreLink>
          </SectionActions>
        </Section>
      )}

      {/* Le recrutement avant le detail du fonctionnement : « Deposer mon
          CV » etait a la septieme section, apres tout le commerce. Le
          mecanicien qui vient pour ca n'a plus a traverser la page. */}
      <RecruitmentBand />

      {/* Génie Sélect vient après l'appel à candidature : la vitrine du
          groupe approfondit la visite sans repousser les huit parcours. */}
      <ExpertisesGrid />

      <HowItWorks />

      <WhyVolta />

      <VerificationLevels />

      <CtaBanner />
    </>
  )
}
