import unittest
from curtain import Curtain, Hand, measure

def pair(span=130,gap=.17,dy=0):
    return (Hand((500-span/2,300),100,gap),Hand((500+span/2,300+dy),100,gap))

class CurtainCheck(unittest.TestCase):
    def setUp(self):
        self.c=Curtain()

    def visible(self):
        result=[self.c.step(t,*pair(w)) for t,w in [(0,130),(67,130),(133,130),(200,180),(267,220)]]
        self.assertEqual(result,[None,None,'arm',None,'reveal'])

    def test_once_and_unlock(self):
        self.visible()
        for t in (333,400,467):
            self.assertIsNone(self.c.step(t,*pair(310,.34)))
        self.c.step(533,*pair(300,.5))
        self.c.step(600,*pair(300,.5))
        self.assertEqual(self.c.step(667,*pair(300,.5)),'release')
        for t in range(734,1390,67):self.assertIsNone(self.c.step(t,*pair()))
        self.assertEqual(self.c.state,'locked')
        self.c.step(1400,*pair(gap=.5))
        self.assertEqual(self.c.state,'idle')

    def test_pinch_false_start(self):
        for t in range(0,650,65):
            self.assertIsNone(self.c.step(t,*pair(gap=.12 if t%130 else .55)))
        self.assertEqual(self.c.state,'idle')

    def test_missing(self):
        self.visible()
        self.assertIsNone(self.c.step(333,None,None))
        self.assertIsNone(self.c.step(400,*pair(240)))
        self.assertEqual(self.c.state,'visible')
        self.assertEqual(self.c.step(600,None,None),'cancel')

    def test_crossing(self):
        self.visible()
        self.assertEqual(self.c.step(333,*pair(-40)),'cancel')

    def test_inverted_pts(self):
        self.c.step(0,*pair())
        with self.assertRaises(ValueError):self.c.step(0,*pair())

    def test_geometry(self):
        pts=[(0,0)]*21
        self.assertIsNone(measure(pts))
        pts[17]=(80,0);pts[4]=(15,18);pts[8]=(15,34)
        self.assertEqual(measure(pts),Hand((15,26),80,.2))

if __name__=='__main__':unittest.main()
